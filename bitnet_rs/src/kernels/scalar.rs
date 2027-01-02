use super::{bf16_to_f32, f16_to_f32, read_f32_le, read_u16_le};

#[inline]
pub fn rmsnorm(out: &mut [f32], x: &[f32], weight: &[f32], eps: f32) {
    let n = x.len();
    let mut ss = 0.0f32;
    for &v in x {
        ss += v * v;
    }
    let inv = 1.0f32 / (ss / n as f32 + eps).sqrt();
    for i in 0..n {
        out[i] = x[i] * inv * weight[i];
    }
}

#[inline]
pub fn softmax(x: &mut [f32]) {
    if x.is_empty() {
        return;
    }
    let mut max_v = f32::NEG_INFINITY;
    for &v in x.iter() {
        if v > max_v {
            max_v = v;
        }
    }
    let mut sum = 0.0f32;
    for v in x.iter_mut() {
        let e = (*v - max_v).exp();
        *v = e;
        sum += e;
    }
    let inv = if sum > 0.0 { 1.0 / sum } else { 0.0 };
    for v in x.iter_mut() {
        *v *= inv;
    }
}

#[inline]
pub fn rope_inplace(
    vec: &mut [f32],
    n_heads: usize,
    head_dim: usize,
    pos: usize,
    rope_theta: f32,
) {
    let half = head_dim / 2;
    let pos_f = pos as f32;
    for h in 0..n_heads {
        let head = &mut vec[h * head_dim..(h + 1) * head_dim];
        for i in 0..half {
            let freq = 1.0f32 / rope_theta.powf((2 * i) as f32 / head_dim as f32);
            let angle = pos_f * freq;
            let (sin, cos) = angle.sin_cos();
            let x0 = head[i];
            let x1 = head[i + half];
            head[i] = x0 * cos - x1 * sin;
            head[i + half] = x0 * sin + x1 * cos;
        }
    }
}

#[inline]
pub fn quantize_i8_s(x: &[f32], out: &mut [i8]) -> (f32, i32) {
    let mut amax = 0.0f32;
    for &v in x {
        let a = v.abs();
        if a > amax {
            amax = a;
        }
    }
    let scale = if amax > 0.0 { 127.0 / amax } else { 0.0 };
    let mut sum = 0i32;
    for (&v, dst) in x.iter().zip(out.iter_mut()) {
        let q = (v * scale).round().clamp(-128.0, 127.0) as i8;
        *dst = q;
        sum += q as i32;
    }
    (scale, sum)
}

/// BitNet I2_S 128-element interleaved `{0, 1, 2}` dot product.
#[inline]
pub fn vec_dot_i2_s_i8_s(w_row: &[u8], act: &[i8]) -> i32 {
    let n = act.len();
    let n_blocks = n / 128;
    let mut sum = 0i32;
    for b in 0..n_blocks {
        let px = &w_row[b * 32..(b + 1) * 32];
        let py = &act[b * 128..(b + 1) * 128];
        for gp in 0..32 {
            let byte = px[gp];
            sum += ((byte >> 6) & 0x03) as i32 * py[gp] as i32;
            sum += ((byte >> 4) & 0x03) as i32 * py[gp + 32] as i32;
            sum += ((byte >> 2) & 0x03) as i32 * py[gp + 64] as i32;
            sum += (byte & 0x03) as i32 * py[gp + 96] as i32;
        }
    }
    for i in (n_blocks * 128)..n {
        let blk = i / 128;
        let rem = i % 128;
        let grp = rem / 32;
        let gp = rem % 32;
        let w = ((w_row[blk * 32 + gp] >> (6 - 2 * grp)) & 0x03) as i32;
        sum += w * act[i] as i32;
    }
    sum
}

#[inline]
pub fn vec_dot_f32(a: &[f32], b: &[f32]) -> f32 {
    let mut sum = 0.0f32;
    for (&x, &y) in a.iter().zip(b.iter()) {
        sum += x * y;
    }
    sum
}

pub fn matvec_f32(out: &mut [f32], weights: &[u8], in_dim: usize, out_dim: usize, x: &[f32]) {
    for (row, dst) in out.iter_mut().take(out_dim).enumerate() {
        let base = row * in_dim;
        let mut sum = 0.0f32;
        for col in 0..in_dim {
            sum += read_f32_le(weights, base + col) * x[col];
        }
        *dst = sum;
    }
}

pub fn matvec_f16(out: &mut [f32], weights: &[u8], in_dim: usize, out_dim: usize, x: &[f32]) {
    for (row, dst) in out.iter_mut().take(out_dim).enumerate() {
        let base = row * in_dim;
        let mut sum = 0.0f32;
        for col in 0..in_dim {
            sum += f16_to_f32(read_u16_le(weights, base + col)) * x[col];
        }
        *dst = sum;
    }
}

pub fn matvec_bf16(out: &mut [f32], weights: &[u8], in_dim: usize, out_dim: usize, x: &[f32]) {
    for (row, dst) in out.iter_mut().take(out_dim).enumerate() {
        let base = row * in_dim;
        let mut sum = 0.0f32;
        for col in 0..in_dim {
            sum += bf16_to_f32(read_u16_le(weights, base + col)) * x[col];
        }
        *dst = sum;
    }
}

pub fn matvec_q8_0(out: &mut [f32], weights: &[u8], in_dim: usize, out_dim: usize, x: &[f32]) {
    let blocks_per_row = in_dim / 32;
    let row_bytes = blocks_per_row * 34;
    for (row, dst) in out.iter_mut().take(out_dim).enumerate() {
        let rbytes = &weights[row * row_bytes..(row + 1) * row_bytes];
        let mut sum = 0.0f32;
        for b in 0..blocks_per_row {
            let blk = &rbytes[b * 34..(b + 1) * 34];
            let scale = f16_to_f32(u16::from_le_bytes([blk[0], blk[1]]));
            let xb = &x[b * 32..(b + 1) * 32];
            let mut bsum = 0.0f32;
            for i in 0..32 {
                bsum += (blk[2 + i] as i8 as f32) * xb[i];
            }
            sum += bsum * scale;
        }
        *dst = sum;
    }
}
