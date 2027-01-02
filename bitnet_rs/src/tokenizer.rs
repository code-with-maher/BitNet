use std::collections::HashMap;

use crate::error::{BitNetError, Result};
use crate::gguf::{GgufFile, MetadataValue};

pub struct Tokenizer {
    vocab: Vec<String>,
    scores: Vec<f32>,
    token_to_id: HashMap<String, u32>,
    pub bos_id: u32,
    pub eos_id: u32,
    pub eot_id: Option<u32>,
}

impl Tokenizer {
    pub fn from_gguf(gguf: &GgufFile) -> Result<Self> {
        let tokens_arr = gguf
            .metadata
            .get("tokenizer.ggml.tokens")
            .and_then(MetadataValue::as_array)
            .ok_or_else(|| BitNetError::MissingMetadata("tokenizer.ggml.tokens".into()))?;

        let mut vocab = Vec::with_capacity(tokens_arr.len());
        let mut token_to_id = HashMap::with_capacity(tokens_arr.len());
        for (idx, val) in tokens_arr.iter().enumerate() {
            let s = val.as_str().unwrap_or("").to_string();
            token_to_id.insert(s.clone(), idx as u32);
            vocab.push(s);
        }

        let scores = gguf
            .metadata
            .get("tokenizer.ggml.scores")
            .and_then(MetadataValue::as_array)
            .map(|arr| arr.iter().map(|v| v.as_f32().unwrap_or(0.0)).collect())
            .unwrap_or_else(|| vec![0.0; vocab.len()]);

        let bos_id = gguf
            .meta_usize("tokenizer.ggml.bos_token_id")
            .map(|v| v as u32)
            .unwrap_or(1);
        let eos_id = gguf
            .meta_usize("tokenizer.ggml.eos_token_id")
            .map(|v| v as u32)
            .unwrap_or(2);
        let eot_id = token_to_id
            .get("<|eot_id|>")
            .or_else(|| token_to_id.get("<|end|>"))
            .or_else(|| token_to_id.get("<|im_end|>"))
            .copied();

        Ok(Self {
            vocab,
            scores,
            token_to_id,
            bos_id,
            eos_id,
            eot_id,
        })
    }

    #[inline]
    pub fn vocab_size(&self) -> usize {
        self.vocab.len()
    }

    #[inline]
    pub fn is_eog(&self, token: u32) -> bool {
        token == self.eos_id || self.eot_id == Some(token)
    }

    pub fn encode(&self, text: &str, add_bos: bool) -> Vec<u32> {
        let mut out = Vec::with_capacity(text.len() + 2);
        if add_bos {
            out.push(self.bos_id);
        }
        if text.is_empty() {
            return out;
        }

        // Convert spaces to SentencePiece '▁' when present in vocab
        let normalized = if self.token_to_id.contains_key("▁") {
            text.replace(' ', "▁")
        } else {
            text.to_string()
        };

        // Initial character/byte tokenization
        let mut symbols: Vec<String> = Vec::with_capacity(normalized.len());
        for ch in normalized.chars() {
            let s = ch.to_string();
            if self.token_to_id.contains_key(&s) {
                symbols.push(s);
            } else {
                for b in ch.to_string().as_bytes() {
                    symbols.push(format!("<0x{b:02X}>"));
                }
            }
        }

        // Greedy score-based merge loop (BPE / SentencePiece)
        while symbols.len() >= 2 {
            let mut best_score = f32::NEG_INFINITY;
            let mut best_idx = None;
            let mut best_merged = String::new();

            for i in 0..(symbols.len() - 1) {
                let mut merged = String::with_capacity(symbols[i].len() + symbols[i + 1].len());
                merged.push_str(&symbols[i]);
                merged.push_str(&symbols[i + 1]);
                if let Some(&id) = self.token_to_id.get(&merged) {
                    let score = self.scores.get(id as usize).copied().unwrap_or(0.0);
                    if score > best_score {
                        best_score = score;
                        best_idx = Some(i);
                        best_merged = merged;
                    }
                }
            }

            if let Some(idx) = best_idx {
                symbols[idx] = best_merged;
                symbols.remove(idx + 1);
            } else {
                break;
            }
        }

        for sym in symbols {
            if let Some(&id) = self.token_to_id.get(&sym) {
                out.push(id);
            } else {
                for b in sym.as_bytes() {
                    if let Some(&id) = self.token_to_id.get(&format!("<0x{b:02X}>")) {
                        out.push(id);
                    }
                }
            }
        }

        out
    }

    pub fn decode_token_bytes(&self, token: u32) -> Vec<u8> {
        let Some(piece) = self.vocab.get(token as usize) else {
            return Vec::new();
        };
        if piece.len() == 6 && piece.starts_with("<0x") && piece.ends_with('>')
            && let Ok(byte) = u8::from_str_radix(&piece[3..5], 16)
        {
            return vec![byte];
        }
        piece.replace('▁', " ").into_bytes()
    }
}
