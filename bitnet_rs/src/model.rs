use crate::error::{BitNetError, Result};
use crate::gguf::{GgmlType, GgufFile};
use crate::kernels;

/// Allowed BitNet b1.58 architecture names found in official and community GGUF models.
fn is_bitnet_architecture(arch: &str) -> bool {
    let lower = arch.to_ascii_lowercase();
    lower.contains("bitnet") || lower == "bitnet-25" || lower == "bitnet-b1.58"
}

#[derive(Debug, Clone)]
pub struct BitNetConfig {
    pub arch: String,
    pub model_name: String,
    pub dim: usize,
    pub hidden_dim: usize,
    pub n_layers: usize,
    pub n_heads: usize,
    pub n_kv_heads: usize,
    pub head_dim: usize,
    pub vocab_size: usize,
    pub max_seq_len: usize,
    pub rms_norm_eps: f32,
    pub rope_theta: f32,
}

impl BitNetConfig {
    pub fn from_gguf(gguf: &GgufFile) -> Result<Self> {
        let arch = gguf
            .architecture()
            .ok_or_else(|| BitNetError::MissingMetadata("general.architecture".into()))?
            .to_string();

        // Enforce BitNet b1.58 models ONLY as explicitly requested.
        if !is_bitnet_architecture(&arch) {
            return Err(BitNetError::UnsupportedModel(format!(
                "architecture '{arch}' is rejected — this engine runs BitNet b1.58 models only"
            )));
        }

        let p = |suffix: &str| format!("{arch}.{suffix}");
        let dim = gguf
            .meta_usize(&p("embedding_length"))
            .ok_or_else(|| BitNetError::MissingMetadata(p("embedding_length")))?;
        let hidden_dim = gguf
            .meta_usize(&p("feed_forward_length"))
            .ok_or_else(|| BitNetError::MissingMetadata(p("feed_forward_length")))?;
        let n_layers = gguf
            .meta_usize(&p("block_count"))
            .ok_or_else(|| BitNetError::MissingMetadata(p("block_count")))?;
        let n_heads = gguf
            .meta_usize(&p("attention.head_count"))
            .ok_or_else(|| BitNetError::MissingMetadata(p("attention.head_count")))?;
        let n_kv_heads = gguf
            .meta_usize(&p("attention.head_count_kv"))
            .unwrap_or(n_heads);
        let max_seq_len = gguf.meta_usize(&p("context_length")).unwrap_or(4096);
        let rms_norm_eps = gguf
            .meta_f32(&p("attention.layer_norm_rms_epsilon"))
            .unwrap_or(1e-5);
        let rope_theta = gguf.meta_f32(&p("rope.freq_base")).unwrap_or(500_000.0);

        let embd = gguf
            .tensors
            .get("token_embd.weight")
            .ok_or_else(|| BitNetError::MissingTensor("token_embd.weight".into()))?;
        let vocab_size = embd.dims.last().copied().unwrap_or(0);
        if vocab_size == 0 || n_heads == 0 || dim % n_heads != 0 {
            return Err(BitNetError::InvalidShape(
                "invalid BitNet embedding or head dimensions".into(),
            ));
        }

        Ok(Self {
            arch,
            model_name: gguf
                .model_name()
                .unwrap_or("BitNet-b1.58")
                .to_string(),
            dim,
            hidden_dim,
            n_layers,
            n_heads,
            n_kv_heads,
            head_dim: dim / n_heads,
            vocab_size,
            max_seq_len,
            rms_norm_eps,
            rope_theta,
        })
    }
}

struct TensorRef {
    name: String,
    dtype: GgmlType,
    in_dim: usize,
    out_dim: usize,
}

impl TensorRef {
    fn from_gguf(gguf: &GgufFile, name: &str) -> Result<Self> {
        let info = gguf
            .tensors
            .get(name)
            .ok_or_else(|| BitNetError::MissingTensor(name.to_string()))?;
        let (in_dim, out_dim) = if info.dims.len() >= 2 {
            (info.dims[0], info.dims[1])
        } else {
            (info.dims.first().copied().unwrap_or(0), 1)
        };
        Ok(Self {
            name: name.to_string(),
            dtype: info.dtype,
            in_dim,
            out_dim,
        })
    }

    fn optional(gguf: &GgufFile, name: &str) -> Option<Self> {
        Self::from_gguf(gguf, name).ok()
    }
}

struct LayerRefs {
    attn_norm: Vec<f32>,
    attn_sub_norm: Option<Vec<f32>>,
    ffn_norm: Vec<f32>,
    ffn_sub_norm: Option<Vec<f32>>,
    wq: TensorRef,
    wk: TensorRef,
    wv: TensorRef,
    wo: TensorRef,
    w_gate: TensorRef,
    w_up: TensorRef,
    w_down: TensorRef,
}

pub struct KvCache {
    pub k: Vec<f32>,
    pub v: Vec<f32>,
    pub max_seq: usize,
    pub kv_dim: usize,
    pub n_layers: usize,
}

impl KvCache {
    pub fn new(n_layers: usize, max_seq: usize, kv_dim: usize) -> Self {
        let total = n_layers * max_seq * kv_dim;
        Self {
            k: vec![0.0; total],
            v: vec![0.0; total],
            max_seq,
            kv_dim,
            n_layers,
        }
    }

    pub fn clear(&mut self) {
        self.k.fill(0.0);
        self.v.fill(0.0);
    }

    #[inline]
    fn slot(&mut self, layer: usize, pos: usize) -> (&mut [f32], &mut [f32]) {
        let off = (layer * self.max_seq + pos) * self.kv_dim;
        (
            &mut self.k[off..off + self.kv_dim],
            &mut self.v[off..off + self.kv_dim],
        )
    }

    #[inline]
    fn key_at(&self, layer: usize, pos: usize) -> &[f32] {
        let off = (layer * self.max_seq + pos) * self.kv_dim;
        &self.k[off..off + self.kv_dim]
    }

    #[inline]
    fn val_at(&self, layer: usize, pos: usize) -> &[f32] {
        let off = (layer * self.max_seq + pos) * self.kv_dim;
        &self.v[off..off + self.kv_dim]
    }
}

pub struct BitNetModel {
    pub config: BitNetConfig,
    gguf: GgufFile,
    token_embd: TensorRef,
    output_norm: Vec<f32>,
    output_weight: Option<TensorRef>,
    layers: Vec<LayerRefs>,
}

impl BitNetModel {
    pub fn load(gguf: GgufFile) -> Result<Self> {
        let config = BitNetConfig::from_gguf(&gguf)?;
        let token_embd = TensorRef::from_gguf(&gguf, "token_embd.weight")?;
        let output_norm = read_vec_f32(&gguf, "output_norm.weight")?;
        let output_weight = TensorRef::optional(&gguf, "output.weight");

        let mut layers = Vec::with_capacity(config.n_layers);
        for l in 0..config.n_layers {
            let p = |s: &str| format!("blk.{l}.{s}");
            layers.push(LayerRefs {
                attn_norm: read_vec_f32(&gguf, &p("attn_norm.weight"))?,
                attn_sub_norm: read_vec_f32(&gguf, &p("attn_sub_norm.weight")).ok(),
                ffn_norm: read_vec_f32(&gguf, &p("ffn_norm.weight"))?,
                ffn_sub_norm: read_vec_f32(&gguf, &p("ffn_sub_norm.weight")).ok(),
                wq: TensorRef::from_gguf(&gguf, &p("attn_q.weight"))?,
                wk: TensorRef::from_gguf(&gguf, &p("attn_k.weight"))?,
                wv: TensorRef::from_gguf(&gguf, &p("attn_v.weight"))?,
                wo: TensorRef::from_gguf(&gguf, &p("attn_output.weight"))?,
                w_gate: TensorRef::from_gguf(&gguf, &p("ffn_gate.weight"))?,
                w_up: TensorRef::from_gguf(&gguf, &p("ffn_up.weight"))?,
                w_down: TensorRef::from_gguf(&gguf, &p("ffn_down.weight"))?,
            });
        }

        Ok(Self {
            config,
            gguf,
            token_embd,
            output_norm,
            output_weight,
            layers,
        })
    }

    pub fn forward(&self, token: u32, pos: usize, kv: &mut KvCache, logits_out: &mut [f32]) -> Result<()> {
        let cfg = &self.config;
        let dim = cfg.dim;
        let kv_dim = cfg.n_kv_heads * cfg.head_dim;
        let kv_mul = cfg.n_heads / cfg.n_kv_heads;
        let hd = cfg.head_dim;

        let mut x = vec![0.0f32; dim];
        self.embed_token(token as usize, &mut x)?;

        let mut xb = vec![0.0f32; dim];
        let mut xb2 = vec![0.0f32; dim];
        let mut q = vec![0.0f32; dim];
        let mut att = vec![0.0f32; pos + 1];
        let mut gate = vec![0.0f32; cfg.hidden_dim];
        let mut up = vec![0.0f32; cfg.hidden_dim];
        let mut ffn_buf = vec![0.0f32; cfg.hidden_dim];
        let mut act_q_dim = vec![0i8; dim];
        let mut act_q_hid = vec![0i8; cfg.hidden_dim];

        for (l, layer) in self.layers.iter().enumerate() {
            // 1. Attention RMSNorm
            kernels::rmsnorm(&mut xb, &x, &layer.attn_norm, cfg.rms_norm_eps);

            // 2. Q, K, V projections
            let (act_scale, act_sum) = kernels::quantize_i8_s(&xb, &mut act_q_dim);
            self.matvec(&mut q, &layer.wq, &xb, &act_q_dim, act_scale, act_sum)?;
            {
                let (k_slot, v_slot) = kv.slot(l, pos);
                self.matvec(k_slot, &layer.wk, &xb, &act_q_dim, act_scale, act_sum)?;
                self.matvec(v_slot, &layer.wv, &xb, &act_q_dim, act_scale, act_sum)?;
                kernels::rope_inplace(k_slot, cfg.n_kv_heads, hd, pos, cfg.rope_theta);
            }
            kernels::rope_inplace(&mut q, cfg.n_heads, hd, pos, cfg.rope_theta);

            // 3. Multi-head / Grouped-query causal attention
            xb2.fill(0.0);
            let inv_sqrt_hd = 1.0f32 / (hd as f32).sqrt();
            for h in 0..cfg.n_heads {
                let qh = &q[h * hd..(h + 1) * hd];
                let kvh = h / kv_mul;
                for (t, a) in att.iter_mut().enumerate().take(pos + 1) {
                    let kh = &kv.key_at(l, t)[kvh * hd..(kvh + 1) * hd];
                    *a = kernels::vec_dot_f32(qh, kh) * inv_sqrt_hd;
                }
                kernels::softmax(&mut att[..=pos]);
                let out_h = &mut xb2[h * hd..(h + 1) * hd];
                for (t, &w) in att.iter().enumerate().take(pos + 1) {
                    let vh = &kv.val_at(l, t)[kvh * hd..(kvh + 1) * hd];
                    for d in 0..hd {
                        out_h[d] += w * vh[d];
                    }
                }
            }

            // 4. Optional BitNet SubLN before output projection
            let attn_in = if let Some(sub) = &layer.attn_sub_norm {
                kernels::rmsnorm(&mut xb, &xb2, sub, cfg.rms_norm_eps);
                &xb
            } else {
                &xb2
            };
            let (s_o, sum_o) = kernels::quantize_i8_s(attn_in, &mut act_q_dim);
            self.matvec(&mut q, &layer.wo, attn_in, &act_q_dim, s_o, sum_o)?;
            for i in 0..dim {
                x[i] += q[i];
            }

            // 5. FFN RMSNorm + ReLU² gated MLP (BitNet b1.58)
            kernels::rmsnorm(&mut xb, &x, &layer.ffn_norm, cfg.rms_norm_eps);
            let (s_f, sum_f) = kernels::quantize_i8_s(&xb, &mut act_q_dim);
            self.matvec(&mut gate, &layer.w_gate, &xb, &act_q_dim, s_f, sum_f)?;
            self.matvec(&mut up, &layer.w_up, &xb, &act_q_dim, s_f, sum_f)?;
            kernels::relu_squared_mul(&mut ffn_buf, &gate, &up);

            // 6. Optional BitNet FFN SubLN before down projection
            if let Some(sub) = &layer.ffn_sub_norm {
                let mut normed = vec![0.0f32; cfg.hidden_dim];
                kernels::rmsnorm(&mut normed, &ffn_buf, sub, cfg.rms_norm_eps);
                let (s_d, sum_d) = kernels::quantize_i8_s(&normed, &mut act_q_hid);
                self.matvec(&mut xb2, &layer.w_down, &normed, &act_q_hid, s_d, sum_d)?;
            } else {
                let (s_d, sum_d) = kernels::quantize_i8_s(&ffn_buf, &mut act_q_hid);
                self.matvec(&mut xb2, &layer.w_down, &ffn_buf, &act_q_hid, s_d, sum_d)?;
            }
            for i in 0..dim {
                x[i] += xb2[i];
            }
        }

        // Final norm + LM head projection
        kernels::rmsnorm(&mut xb, &x, &self.output_norm, cfg.rms_norm_eps);
        let head = self.output_weight.as_ref().unwrap_or(&self.token_embd);
        let (s_h, sum_h) = kernels::quantize_i8_s(&xb, &mut act_q_dim);
        self.matvec(logits_out, head, &xb, &act_q_dim, s_h, sum_h)?;

        let _ = kv_dim;
        Ok(())
    }

    fn embed_token(&self, token_id: usize, out: &mut [f32]) -> Result<()> {
        let (_, bytes) = self.gguf.get_tensor(&self.token_embd.name)?;
        let dim = self.config.dim;
        match self.token_embd.dtype {
            GgmlType::F32 => {
                let base = token_id * dim;
                for (i, dst) in out.iter_mut().take(dim).enumerate() {
                    *dst = kernels::read_f32_le(bytes, base + i);
                }
            }
            GgmlType::F16 => {
                let base = token_id * dim;
                for (i, dst) in out.iter_mut().take(dim).enumerate() {
                    *dst = kernels::f16_to_f32(kernels::read_u16_le(bytes, base + i));
                }
            }
            GgmlType::BF16 => {
                let base = token_id * dim;
                for (i, dst) in out.iter_mut().take(dim).enumerate() {
                    *dst = kernels::bf16_to_f32(kernels::read_u16_le(bytes, base + i));
                }
            }
            other => {
                return Err(BitNetError::UnsupportedTensorType {
                    name: self.token_embd.name.clone(),
                    dtype: other.as_u32(),
                });
            }
        }
        Ok(())
    }

    fn matvec(
        &self,
        out: &mut [f32],
        tensor: &TensorRef,
        x_f32: &[f32],
        act_q: &[i8],
        act_scale: f32,
        act_sum: i32,
    ) -> Result<()> {
        let (_, bytes) = self.gguf.get_tensor(&tensor.name)?;
        match tensor.dtype {
            GgmlType::I2S => {
                kernels::matvec_i2_s(out, bytes, tensor.in_dim, tensor.out_dim, act_q, act_scale, act_sum);
            }
            GgmlType::F32 => {
                kernels::scalar::matvec_f32(out, bytes, tensor.in_dim, tensor.out_dim, x_f32);
            }
            GgmlType::F16 => {
                kernels::scalar::matvec_f16(out, bytes, tensor.in_dim, tensor.out_dim, x_f32);
            }
            GgmlType::BF16 => {
                kernels::scalar::matvec_bf16(out, bytes, tensor.in_dim, tensor.out_dim, x_f32);
            }
            GgmlType::Q8_0 => {
                kernels::scalar::matvec_q8_0(out, bytes, tensor.in_dim, tensor.out_dim, x_f32);
            }
            other => {
                return Err(BitNetError::UnsupportedTensorType {
                    name: tensor.name.clone(),
                    dtype: other.as_u32(),
                });
            }
        }
        Ok(())
    }
}

fn read_vec_f32(gguf: &GgufFile, name: &str) -> Result<Vec<f32>> {
    let (info, bytes) = gguf.get_tensor(name)?;
    let n = info.n_elements();
    let mut out = vec![0.0f32; n];
    match info.dtype {
        GgmlType::F32 => {
            for (i, dst) in out.iter_mut().enumerate() {
                *dst = kernels::read_f32_le(bytes, i);
            }
        }
        GgmlType::F16 => {
            for (i, dst) in out.iter_mut().enumerate() {
                *dst = kernels::f16_to_f32(kernels::read_u16_le(bytes, i));
            }
        }
        GgmlType::BF16 => {
            for (i, dst) in out.iter_mut().enumerate() {
                *dst = kernels::bf16_to_f32(kernels::read_u16_le(bytes, i));
            }
        }
        other => {
            return Err(BitNetError::UnsupportedTensorType {
                name: name.to_string(),
                dtype: other.as_u32(),
            });
        }
    }
    Ok(out)
}
