#[cfg(target_arch = "aarch64")]
use std::arch::aarch64::*;

/// ARM64 NEON kernel for BitNet I2_S 128-element interleaved `{0, 1, 2}` dot product
/// with `I8_S` quantized activations.
#[target_feature(enable = "neon")]
pub unsafe fn vec_dot_i2_s_i8_s_neon(w_row: &[u8], act: &[i8]) -> i32 {
    unsafe {
        let n = act.len();
        let n_blocks = n / 128;
        let mask = vdupq_n_u8(0x03);
        let mut accu = vdupq_n_s32(0);

        let w_ptr = w_row.as_ptr();
        let a_ptr = act.as_ptr();

        for b in 0..n_blocks {
            let px = w_ptr.add(b * 32);
            let py = a_ptr.add(b * 128);

            let p0 = vld1q_u8(px);
            let p1 = vld1q_u8(px.add(16));

            let x0_0 = vreinterpretq_s8_u8(vandq_u8(vshrq_n_u8::<6>(p0), mask));
            let x0_1 = vreinterpretq_s8_u8(vandq_u8(vshrq_n_u8::<4>(p0), mask));
            let x0_2 = vreinterpretq_s8_u8(vandq_u8(vshrq_n_u8::<2>(p0), mask));
            let x0_3 = vreinterpretq_s8_u8(vandq_u8(p0, mask));

            let x1_0 = vreinterpretq_s8_u8(vandq_u8(vshrq_n_u8::<6>(p1), mask));
            let x1_1 = vreinterpretq_s8_u8(vandq_u8(vshrq_n_u8::<4>(p1), mask));
            let x1_2 = vreinterpretq_s8_u8(vandq_u8(vshrq_n_u8::<2>(p1), mask));
            let x1_3 = vreinterpretq_s8_u8(vandq_u8(p1, mask));

            let y0_0 = vld1q_s8(py);
            let y1_0 = vld1q_s8(py.add(16));
            let y0_1 = vld1q_s8(py.add(32));
            let y1_1 = vld1q_s8(py.add(48));
            let y0_2 = vld1q_s8(py.add(64));
            let y1_2 = vld1q_s8(py.add(80));
            let y0_3 = vld1q_s8(py.add(96));
            let y1_3 = vld1q_s8(py.add(112));

            let mut sum16 = vdupq_n_s16(0);
            sum16 = vmlal_s8(sum16, vget_low_s8(x0_0), vget_low_s8(y0_0));
            sum16 = vmlal_s8(sum16, vget_high_s8(x0_0), vget_high_s8(y0_0));
            sum16 = vmlal_s8(sum16, vget_low_s8(x1_0), vget_low_s8(y1_0));
            sum16 = vmlal_s8(sum16, vget_high_s8(x1_0), vget_high_s8(y1_0));

            sum16 = vmlal_s8(sum16, vget_low_s8(x0_1), vget_low_s8(y0_1));
            sum16 = vmlal_s8(sum16, vget_high_s8(x0_1), vget_high_s8(y0_1));
            sum16 = vmlal_s8(sum16, vget_low_s8(x1_1), vget_low_s8(y1_1));
            sum16 = vmlal_s8(sum16, vget_high_s8(x1_1), vget_high_s8(y1_1));

            sum16 = vmlal_s8(sum16, vget_low_s8(x0_2), vget_low_s8(y0_2));
            sum16 = vmlal_s8(sum16, vget_high_s8(x0_2), vget_high_s8(y0_2));
            sum16 = vmlal_s8(sum16, vget_low_s8(x1_2), vget_low_s8(y1_2));
            sum16 = vmlal_s8(sum16, vget_high_s8(x1_2), vget_high_s8(y1_2));

            sum16 = vmlal_s8(sum16, vget_low_s8(x0_3), vget_low_s8(y0_3));
            sum16 = vmlal_s8(sum16, vget_high_s8(x0_3), vget_high_s8(y0_3));
            sum16 = vmlal_s8(sum16, vget_low_s8(x1_3), vget_low_s8(y1_3));
            sum16 = vmlal_s8(sum16, vget_high_s8(x1_3), vget_high_s8(y1_3));

            accu = vpadalq_s16(accu, sum16);
        }

        let mut sumi = vaddvq_s32(accu);
        for i in (n_blocks * 128)..n {
            let blk = i / 128;
            let rem = i % 128;
            let grp = rem / 32;
            let gp = rem % 32;
            let w = ((w_row[blk * 32 + gp] >> (6 - 2 * grp)) & 0x03) as i32;
            sumi += w * act[i] as i32;
        }
        sumi
    }
}

/// Vectorized ARM64 NEON `f32` dot product.
#[target_feature(enable = "neon")]
pub unsafe fn vec_dot_f32_neon(a: &[f32], b: &[f32]) -> f32 {
    unsafe {
        let n = a.len().min(b.len());
        let mut i = 0usize;
        let mut acc = vdupq_n_f32(0.0);
        while i + 4 <= n {
            let va = vld1q_f32(a.as_ptr().add(i));
            let vb = vld1q_f32(b.as_ptr().add(i));
            acc = vfmaq_f32(acc, va, vb);
            i += 4;
        }
        let mut sum = vaddvq_f32(acc);
        while i < n {
            sum += a[i] * b[i];
            i += 1;
        }
        sum
    }
}

/// Vectorized ARM64 NEON RMSNorm.
#[target_feature(enable = "neon")]
pub unsafe fn rmsnorm_neon(out: &mut [f32], x: &[f32], weight: &[f32], eps: f32) {
    unsafe {
        let n = x.len();
        let mut i = 0usize;
        let mut acc = vdupq_n_f32(0.0);
        while i + 4 <= n {
            let vx = vld1q_f32(x.as_ptr().add(i));
            acc = vfmaq_f32(acc, vx, vx);
            i += 4;
        }
        let mut ss = vaddvq_f32(acc);
        while i < n {
            ss += x[i] * x[i];
            i += 1;
        }
        let inv = 1.0f32 / (ss / n as f32 + eps).sqrt();
        let vinv = vdupq_n_f32(inv);

        let mut j = 0usize;
        while j + 4 <= n {
            let vx = vld1q_f32(x.as_ptr().add(j));
            let vw = vld1q_f32(weight.as_ptr().add(j));
            let vo = vmulq_f32(vmulq_f32(vx, vinv), vw);
            vst1q_f32(out.as_mut_ptr().add(j), vo);
            j += 4;
        }
        while j < n {
            out[j] = x[j] * inv * weight[j];
            j += 1;
        }
    }
}

/// Vectorized ARM64 NEON activation quantization (`f32` -> `i8` `I8_S`).
#[target_feature(enable = "neon")]
pub unsafe fn quantize_i8_s_neon(x: &[f32], out: &mut [i8]) -> (f32, i32) {
    unsafe {
        let n = x.len();
        let mut i = 0usize;
        let mut vmax = vdupq_n_f32(0.0);
        while i + 4 <= n {
            let vx = vabsq_f32(vld1q_f32(x.as_ptr().add(i)));
            vmax = vmaxq_f32(vmax, vx);
            i += 4;
        }
        let mut amax = vmaxvq_f32(vmax);
        while i < n {
            let a = x[i].abs();
            if a > amax {
                amax = a;
            }
            i += 1;
        }

        let scale = if amax > 0.0 { 127.0 / amax } else { 0.0 };
        let vscale = vdupq_n_f32(scale);
        let mut sum = 0i32;

        let mut j = 0usize;
        while j + 4 <= n {
            let vx = vmulq_f32(vld1q_f32(x.as_ptr().add(j)), vscale);
            let vi = vcvtnq_s32_f32(vx);
            let mut tmp = [0i32; 4];
            vst1q_s32(tmp.as_mut_ptr(), vi);
            for k in 0..4 {
                let q = tmp[k].clamp(-128, 127) as i8;
                out[j + k] = q;
                sum += q as i32;
            }
            j += 4;
        }
        while j < n {
            let q = (x[j] * scale).round().clamp(-128.0, 127.0) as i8;
            out[j] = q;
            sum += q as i32;
            j += 1;
        }
        (scale, sum)
    }
}
