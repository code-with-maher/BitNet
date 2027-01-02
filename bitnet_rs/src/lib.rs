pub mod error;
pub mod ffi;
pub mod gguf;
pub mod kernels;
pub mod mmap;
pub mod model;
pub mod sampler;
pub mod tokenizer;

use std::path::Path;
use std::sync::atomic::{AtomicBool, Ordering};
use std::time::Instant;

use error::{BitNetError, Result};
use gguf::GgufFile;
use model::{BitNetModel, KvCache};
use sampler::{Sampler, SamplerConfig};
use tokenizer::Tokenizer;

#[derive(Debug, Clone)]
pub struct GenerationStats {
    pub prompt_tokens: usize,
    pub generated_tokens: usize,
    pub prompt_ms: f64,
    pub gen_ms: f64,
    pub ctx_used: usize,
    pub ctx_max: usize,
    pub stopped: bool,
}

pub struct EngineState {
    pub model: BitNetModel,
    pub tokenizer: Tokenizer,
    pub kv_cache: KvCache,
    pub sampler: Sampler,
    pub ctx_size: usize,
    pub current_pos: usize,
    pub system_prompt_pos: usize,
    pub has_chat_template: bool,
}

impl EngineState {
    pub fn load<P: AsRef<Path>>(
        path: P,
        n_ctx: usize,
        sampler_cfg: SamplerConfig,
    ) -> Result<Self> {
        let gguf = GgufFile::open(path)?;
        let has_chat_template = gguf.chat_template().is_some();
        let tokenizer = Tokenizer::from_gguf(&gguf)?;
        let model = BitNetModel::load(gguf)?;

        let final_ctx = n_ctx.clamp(256, model.config.max_seq_len.max(256));
        let kv_dim = model.config.n_kv_heads * model.config.head_dim;
        let kv_cache = KvCache::new(model.config.n_layers, final_ctx, kv_dim);

        Ok(Self {
            model,
            tokenizer,
            kv_cache,
            sampler: Sampler::new(sampler_cfg),
            ctx_size: final_ctx,
            current_pos: 0,
            system_prompt_pos: 0,
            has_chat_template,
        })
    }

    pub fn reset_chat(&mut self, system_prompt: &str, stop_flag: &AtomicBool) -> Result<usize> {
        self.kv_cache.clear();
        self.sampler.reset();
        self.current_pos = 0;
        self.system_prompt_pos = 0;

        if system_prompt.trim().is_empty() {
            return Ok(0);
        }

        let formatted = format!("{system_prompt}\n\n");
        let tokens = self.tokenizer.encode(&formatted, true);
        let max_sys = (self.ctx_size / 2).max(16);
        let count = tokens.len().min(max_sys);
        let mut logits = vec![0.0f32; self.model.config.vocab_size];

        for &tok in &tokens[..count] {
            if stop_flag.load(Ordering::Relaxed) {
                break;
            }
            self.model.forward(tok, self.current_pos, &mut self.kv_cache, &mut logits)?;
            self.current_pos += 1;
        }
        self.system_prompt_pos = self.current_pos;
        Ok(self.current_pos)
    }

    pub fn generate<F>(
        &mut self,
        user_prompt: &str,
        max_new_tokens: usize,
        stop_flag: &AtomicBool,
        mut on_utf8_bytes: F,
    ) -> Result<GenerationStats>
    where
        F: FnMut(&[u8]),
    {
        if self.ctx_size < 16 {
            return Err(BitNetError::Runtime("context size too small".into()));
        }

        let formatted = format!("المستخدم: {user_prompt}\nالمساعد: ");
        let add_bos = self.current_pos == 0;
        let prompt_tokens = self.tokenizer.encode(&formatted, add_bos);

        let max_prompt = self.ctx_size.saturating_sub(16).max(8);
        let prompt_slice = if prompt_tokens.len() > max_prompt {
            &prompt_tokens[prompt_tokens.len() - max_prompt..]
        } else {
            &prompt_tokens[..]
        };

        let mut logits = vec![0.0f32; self.model.config.vocab_size];
        let t_pp0 = Instant::now();
        for &tok in prompt_slice {
            if stop_flag.load(Ordering::Relaxed) {
                return Ok(GenerationStats {
                    prompt_tokens: 0,
                    generated_tokens: 0,
                    prompt_ms: 0.0,
                    gen_ms: 0.0,
                    ctx_used: self.current_pos,
                    ctx_max: self.ctx_size,
                    stopped: true,
                });
            }
            if self.current_pos >= self.ctx_size - 4 {
                self.kv_cache.clear();
                self.current_pos = 0;
            }
            self.model.forward(tok, self.current_pos, &mut self.kv_cache, &mut logits)?;
            self.current_pos += 1;
        }
        let prompt_ms = t_pp0.elapsed().as_secs_f64() * 1000.0;

        let mut utf8_buf = Vec::<u8>::new();
        let mut generated = 0usize;
        let mut stopped = false;

        let t_gen0 = Instant::now();
        for _ in 0..max_new_tokens.clamp(1, 4096) {
            if stop_flag.load(Ordering::Relaxed) {
                stopped = true;
                break;
            }
            if self.current_pos >= self.ctx_size - 2 {
                break;
            }

            let next_tok = self.sampler.sample(&mut logits);
            self.sampler.accept(next_tok);

            if self.tokenizer.is_eog(next_tok) {
                break;
            }

            let bytes = self.tokenizer.decode_token_bytes(next_tok);
            utf8_buf.extend_from_slice(&bytes);
            let ready = valid_utf8_prefix_len(&utf8_buf);
            if ready > 0 {
                on_utf8_bytes(&utf8_buf[..ready]);
                utf8_buf.drain(..ready);
            }

            generated += 1;
            self.model
                .forward(next_tok, self.current_pos, &mut self.kv_cache, &mut logits)?;
            self.current_pos += 1;
        }
        let gen_ms = t_gen0.elapsed().as_secs_f64() * 1000.0;

        if !utf8_buf.is_empty() {
            on_utf8_bytes(&utf8_buf);
        }

        Ok(GenerationStats {
            prompt_tokens: prompt_slice.len(),
            generated_tokens: generated,
            prompt_ms,
            gen_ms,
            ctx_used: self.current_pos,
            ctx_max: self.ctx_size,
            stopped,
        })
    }

    pub fn model_info_json(&self) -> String {
        let c = &self.model.config;
        let approx_params = (c.n_layers as u64)
            * ((4 * c.dim as u64 * c.dim as u64) + (3 * c.dim as u64 * c.hidden_dim as u64))
            + (c.vocab_size as u64 * c.dim as u64);
        format!(
            "{{\"desc\":\"BitNet b1.58 (Rust/NEON)\",\"name\":\"{}\",\"arch\":\"{}\",\"sizeBytes\":0,\"params\":{approx_params},\"nCtxTrain\":{},\"nCtx\":{},\"nBatch\":1,\"nThreads\":1,\"nEmbd\":{},\"nLayer\":{},\"nVocab\":{},\"hasChatTemplate\":{}}}",
            json_escape(&c.model_name),
            json_escape(&c.arch),
            c.max_seq_len,
            self.ctx_size,
            c.dim,
            c.n_layers,
            c.vocab_size,
            if self.has_chat_template { "true" } else { "false" }
        )
    }
}

pub fn valid_utf8_prefix_len(s: &[u8]) -> usize {
    match std::str::from_utf8(s) {
        Ok(_) => s.len(),
        Err(e) => {
            if e.error_len().is_some() {
                // Invalid sequence inside buffer — advance past it so streaming never stalls.
                s.len()
            } else {
                e.valid_up_to()
            }
        }
    }
}

pub fn json_escape(input: &str) -> String {
    let mut out = String::with_capacity(input.len());
    for ch in input.chars() {
        match ch {
            '"' => out.push_str("\\\""),
            '\\' => out.push_str("\\\\"),
            '\n' => out.push_str("\\n"),
            '\r' => out.push_str("\\r"),
            '\t' => out.push_str("\\t"),
            c if (c as u32) < 0x20 => {
                use std::fmt::Write;
                let _ = write!(out, "\\u{:04x}", c as u32);
            }
            c => out.push(c),
        }
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::gguf::{GgmlType, GgufFile};

    #[test]
    fn test_i2s_scalar_math_128_interleaved() {
        // 128 elements packed into 32 bytes; all weights = +1 (code 2 -> 0b1010_1010 = 0xAA)
        let w_row = [0xAAu8; 32];
        let mut act = [0i8; 128];
        let mut act_sum = 0i32;
        for (i, a) in act.iter_mut().enumerate() {
            let v = ((i % 7) as i8) - 3;
            *a = v;
            act_sum += v as i32;
        }
        // In {0,1,2} encoding, code 2 is (+1 + 1), so dot - act_sum == +sum(act)
        let dot = kernels::scalar::vec_dot_i2_s_i8_s(&w_row, &act);
        assert_eq!(dot - act_sum, act_sum);
    }

    #[test]
    fn test_quantize_and_rmsnorm() {
        let x = [1.0f32, -2.0, 0.5, 4.0];
        let mut q = [0i8; 4];
        let (scale, sum) = kernels::quantize_i8_s(&x, &mut q);
        assert!(scale > 0.0);
        assert_eq!(q[3], 127);
        assert_eq!(sum, q.iter().map(|&v| v as i32).sum::<i32>());

        let w = [1.0f32; 4];
        let mut out = [0.0f32; 4];
        kernels::rmsnorm(&mut out, &x, &w, 1e-5);
        assert!(out[3] > out[0] && out[1] < 0.0);
    }

    #[test]
    fn test_relu_squared_mul() {
        let gate = [-2.0f32, 0.0, 3.0];
        let up = [5.0f32, 7.0, 2.0];
        let mut out = [0.0f32; 3];
        kernels::relu_squared_mul(&mut out, &gate, &up);
        assert_eq!(out, [0.0, 0.0, 18.0]);
    }

    #[test]
    fn test_utf8_prefix_arabic() {
        let s = "مرحبا".as_bytes();
        // Cut in the middle of the last 2-byte UTF-8 Arabic char
        assert_eq!(valid_utf8_prefix_len(&s[..s.len() - 1]), s.len() - 2);
        assert_eq!(valid_utf8_prefix_len(s), s.len());
    }

    #[test]
    fn test_gguf_rejects_non_bitnet_architecture() {
        let mut buf = Vec::new();
        buf.extend_from_slice(&gguf::GGUF_MAGIC.to_le_bytes());
        buf.extend_from_slice(&3u32.to_le_bytes()); // version 3
        buf.extend_from_slice(&0u64.to_le_bytes()); // 0 tensors
        buf.extend_from_slice(&1u64.to_le_bytes()); // 1 kv
        // key: "general.architecture"
        let key = b"general.architecture";
        buf.extend_from_slice(&(key.len() as u64).to_le_bytes());
        buf.extend_from_slice(key);
        buf.extend_from_slice(&8u32.to_le_bytes()); // STRING
        let val = b"llama";
        buf.extend_from_slice(&(val.len() as u64).to_le_bytes());
        buf.extend_from_slice(val);

        let gguf = GgufFile::from_bytes(buf).expect("valid gguf");
        let err = model::BitNetConfig::from_gguf(&gguf).expect_err("non-bitnet must be rejected");
        assert!(format!("{err}").contains("BitNet b1.58"));
        assert_eq!(GgmlType::I2S.byte_size(128), Some(64));
    }

    #[test]
    fn test_sampler_greedy_and_penalty() {
        let mut sampler = Sampler::new(SamplerConfig {
            temperature: 0.0,
            ..Default::default()
        });
        let mut logits = [0.1f32, 2.5, 1.0, -0.5];
        assert_eq!(sampler.sample(&mut logits), 1);
    }
}
