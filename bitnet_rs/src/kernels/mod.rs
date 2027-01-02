pub mod scalar;

#[cfg(target_arch = "aarch64")]
pub mod neon;

/// IEEE-754 half-precision (f16) to f32 conversion.
#[inline(always)]
pub fn f16_to_f32(h: u16) -> f32 {
    let sign = ((h >> 15) & 1) as u32;
    let exp = ((h >> 10) & 0x1f) as u32;
    let frac = (h & 0x3ff) as u32;
    let bits = if exp == 0 {
        if frac == 0 {
            sign << 31
        } else {
            let mut f = frac;
            let mut e: i32 = -14;
            while (f & 0x400) == 0 {
                f <<= 1;
                e -= 1;
            }
            f &= 0x3ff;
            (sign << 31) | (((e + 127) as u32) << 23) | (f << 13)
        }
    } else if exp == 31 {
        (sign << 31) | 0x7f80_0000 | (frac << 13)
    } else {
        (sign << 31) | ((exp + 112) << 23) | (frac << 13)
    };
    f32::from_bits(bits)
}

#[inline(always)]
pub fn bf16_to_f32(b: u16) -> f32 {
    f32::from_bits((b as u32) << 16)
}

#[inline]
pub fn read_f32_le(bytes: &[u8], index: usize) -> f32 {
    let o = index * 4;
    f32::from_le_bytes([bytes[o], bytes[o + 1], bytes[o + 2], bytes[o + 3]])
}

#[inline]
pub fn read_u16_le(bytes: &[u8], index: usize) -> u16 {
    let o = index * 2;
    u16::from_le_bytes([bytes[o], bytes[o + 1]])
}

#[inline]
pub fn rmsnorm(out: &mut [f32], x: &[f32], weight: &[f32], eps: f32) {
    #[cfg(target_arch = "aarch64")]
    {
        // SAFETY: NEON is mandatory on all aarch64 targets including arm64-v8a Android.
        unsafe { neon::rmsnorm_neon(out, x, weight, eps) };
    }
    #[cfg(not(target_arch = "aarch64"))]
    {
        scalar::rmsnorm(out, x, weight, eps);
    }
}

#[inline]
pub fn softmax(x: &mut [f32]) {
    scalar::softmax(x);
}

#[inline]
pub fn rope_inplace(
    vec: &mut [f32],
    n_heads: usize,
    head_dim: usize,
    pos: usize,
    rope_theta: f32,
) {
    scalar::rope_inplace(vec, n_heads, head_dim, pos, rope_theta);
}

/// BitNet b1.58 ReLU²-gated FFN activation: `out[i] = max(0, gate[i])^2 * up[i]`.
#[inline]
pub fn relu_squared_mul(out: &mut [f32], gate: &[f32], up: &[f32]) {
    for ((o, &g), &u) in out.iter_mut().zip(gate.iter()).zip(up.iter()) {
        let r = g.max(0.0);
        *o = r * r * u;
    }
}

/// Quantizes `f32` activations to `i8` (`I8_S`) using per-vector absmax scaling.
/// Returns `(scale, sum_of_quantized_i8)` needed for BitNet I2_S post-scaling.
#[inline]
pub fn quantize_i8_s(x: &[f32], out: &mut [i8]) -> (f32, i32) {
    #[cfg(target_arch = "aarch64")]
    {
        unsafe { neon::quantize_i8_s_neon(x, out) }
    }
    #[cfg(not(target_arch = "aarch64"))]
    {
        scalar::quantize_i8_s(x, out)
    }
}

/// Dot product of a single BitNet I2_S row (128-element interleaved `{0, 1, 2}`)
/// with `I8_S` quantized activations. Caller subtracts `act_sum` and multiplies
/// by `weight_scale / act_scale`.
#[inline]
pub fn vec_dot_i2_s_i8_s(w_row: &[u8], act: &[i8]) -> i32 {
    #[cfg(target_arch = "aarch64")]
    {
        unsafe { neon::vec_dot_i2_s_i8_s_neon(w_row, act) }
    }
    #[cfg(not(target_arch = "aarch64"))]
    {
        scalar::vec_dot_i2_s_i8_s(w_row, act)
    }
}

#[inline]
pub fn vec_dot_f32(a: &[f32], b: &[f32]) -> f32 {
    #[cfg(target_arch = "aarch64")]
    {
        unsafe { neon::vec_dot_f32_neon(a, b) }
    }
    #[cfg(not(target_arch = "aarch64"))]
    {
        scalar::vec_dot_f32(a, b)
    }
}

/// Matrix-vector multiply for BitNet `I2_S` weight matrix (`out_dim x in_dim`).
pub fn matvec_i2_s(
    out: &mut [f32],
    weights: &[u8],
    in_dim: usize,
    out_dim: usize,
    act_q: &[i8],
    act_scale: f32,
    act_sum: i32,
) {
    let row_bytes = in_dim / 4;
    let scale_offset = out_dim * row_bytes;
    let w_scale = if scale_offset + 4 <= weights.len() {
        f32::from_le_bytes([
            weights[scale_offset],
            weights[scale_offset + 1],
            weights[scale_offset + 2],
            weights[scale_offset + 3],
        ])
    } else {
        1.0
    };
    let post_scale = if act_scale > 0.0 {
        w_scale / act_scale
    } else {
        0.0
    };

    for (row, dst) in out.iter_mut().take(out_dim).enumerate() {
        let start = row * row_bytes;
        let dot = vec_dot_i2_s_i8_s(&weights[start..start + row_bytes], &act_q[..in_dim]);
        *dst = ((dot - act_sum) as f32) * post_scale;
    }
}
