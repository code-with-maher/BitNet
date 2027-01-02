#[derive(Debug, Clone)]
pub struct SamplerConfig {
    pub temperature: f32,
    pub top_p: f32,
    pub top_k: usize,
    pub repeat_penalty: f32,
    pub seed: u64,
}

impl Default for SamplerConfig {
    fn default() -> Self {
        Self {
            temperature: 0.7,
            top_p: 0.9,
            top_k: 40,
            repeat_penalty: 1.1,
            seed: 0x9E37_79B9_7F4A_7C15,
        }
    }
}

pub struct Sampler {
    cfg: SamplerConfig,
    rng_state: u64,
    recent_tokens: Vec<u32>,
}

impl Sampler {
    pub fn new(cfg: SamplerConfig) -> Self {
        let seed = if cfg.seed == 0 {
            0x9E37_79B9_7F4A_7C15
        } else {
            cfg.seed
        };
        Self {
            cfg,
            rng_state: seed,
            recent_tokens: Vec::with_capacity(64),
        }
    }

    pub fn update_config(&mut self, cfg: SamplerConfig) {
        self.cfg = cfg;
    }

    pub fn reset(&mut self) {
        self.recent_tokens.clear();
    }

    pub fn accept(&mut self, token: u32) {
        if self.recent_tokens.len() >= 64 {
            self.recent_tokens.remove(0);
        }
        self.recent_tokens.push(token);
    }

    #[inline]
    fn next_f32(&mut self) -> f32 {
        // xorshift64*
        let mut x = self.rng_state;
        x ^= x >> 12;
        x ^= x << 25;
        x ^= x >> 27;
        self.rng_state = x;
        let v = x.wrapping_mul(0x2545_F491_4F6C_DD1D);
        ((v >> 40) as f32) / ((1u32 << 24) as f32)
    }

    pub fn sample(&mut self, logits: &mut [f32]) -> u32 {
        if logits.is_empty() {
            return 0;
        }

        // Apply repeat penalty over the recent window
        let penalty = self.cfg.repeat_penalty.max(1.0);
        if penalty > 1.001 {
            for &tok in &self.recent_tokens {
                if let Some(l) = logits.get_mut(tok as usize) {
                    if *l > 0.0 {
                        *l /= penalty;
                    } else {
                        *l *= penalty;
                    }
                }
            }
        }

        // Greedy path
        if self.cfg.temperature <= 0.01 {
            let mut best_i = 0usize;
            let mut best_v = logits[0];
            for (i, &v) in logits.iter().enumerate().skip(1) {
                if v > best_v {
                    best_v = v;
                    best_i = i;
                }
            }
            return best_i as u32;
        }

        // Collect candidates and apply top-k
        let mut candidates: Vec<(usize, f32)> = logits
            .iter()
            .enumerate()
            .map(|(i, &v)| (i, v / self.cfg.temperature))
            .collect();

        let k = self.cfg.top_k.min(candidates.len());
        if k > 0 && k < candidates.len() {
            candidates.select_nth_unstable_by(k, |a, b| {
                b.1.partial_cmp(&a.1).unwrap_or(std::cmp::Ordering::Equal)
            });
            candidates.truncate(k);
        }
        candidates.sort_unstable_by(|a, b| {
            b.1.partial_cmp(&a.1).unwrap_or(std::cmp::Ordering::Equal)
        });

        // Softmax over kept candidates
        let max_logit = candidates[0].1;
        let mut sum = 0.0f32;
        for c in &mut candidates {
            let e = (c.1 - max_logit).exp();
            c.1 = e;
            sum += e;
        }
        if sum > 0.0 {
            let inv = 1.0 / sum;
            for c in &mut candidates {
                c.1 *= inv;
            }
        }

        // Top-p (nucleus) truncation
        let top_p = self.cfg.top_p.clamp(0.05, 1.0);
        let mut cumulative = 0.0f32;
        let mut cutoff = candidates.len();
        for (idx, c) in candidates.iter().enumerate() {
            cumulative += c.1;
            if cumulative >= top_p {
                cutoff = idx + 1;
                break;
            }
        }
        candidates.truncate(cutoff);

        // Renormalize & sample
        let kept_sum: f32 = candidates.iter().map(|c| c.1).sum();
        let target = self.next_f32() * kept_sum;
        let mut acc = 0.0f32;
        for &(id, p) in &candidates {
            acc += p;
            if acc >= target {
                return id as u32;
            }
        }
        candidates.last().map(|c| c.0 as u32).unwrap_or(0)
    }
}
