use std::collections::HashMap;
use std::fs::File;
use std::path::Path;

use crate::error::{BitNetError, Result};
use crate::mmap::Mmap;

pub const GGUF_MAGIC: u32 = 0x4655_4747; // "GGUF" little-endian
pub const GGUF_DEFAULT_ALIGNMENT: usize = 32;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
#[repr(u32)]
pub enum GgmlType {
    F32 = 0,
    F16 = 1,
    Q4_0 = 2,
    Q4_1 = 3,
    Q8_0 = 8,
    BF16 = 30,
    TQ1_0 = 34,
    TQ2_0 = 35,
    I2S = 36,
    I8S = 37,
    TL1 = 38,
    TL2 = 39,
    Unknown(u32),
}

impl From<u32> for GgmlType {
    fn from(v: u32) -> Self {
        match v {
            0 => Self::F32,
            1 => Self::F16,
            2 => Self::Q4_0,
            3 => Self::Q4_1,
            8 => Self::Q8_0,
            30 => Self::BF16,
            34 => Self::TQ1_0,
            35 => Self::TQ2_0,
            36 => Self::I2S,
            37 => Self::I8S,
            38 => Self::TL1,
            39 => Self::TL2,
            other => Self::Unknown(other),
        }
    }
}

impl GgmlType {
    pub fn as_u32(self) -> u32 {
        match self {
            Self::F32 => 0,
            Self::F16 => 1,
            Self::Q4_0 => 2,
            Self::Q4_1 => 3,
            Self::Q8_0 => 8,
            Self::BF16 => 30,
            Self::TQ1_0 => 34,
            Self::TQ2_0 => 35,
            Self::I2S => 36,
            Self::I8S => 37,
            Self::TL1 => 38,
            Self::TL2 => 39,
            Self::Unknown(v) => v,
        }
    }

    /// Computes total byte size of a tensor with `n_elements` elements.
    pub fn byte_size(self, n_elements: usize) -> Option<usize> {
        match self {
            Self::F32 => n_elements.checked_mul(4),
            Self::F16 | Self::BF16 => n_elements.checked_mul(2),
            Self::Q8_0 => {
                // block_q8_0: 32 elements -> 2 bytes f16 scale + 32 bytes i8 = 34 bytes
                let blocks = n_elements.div_ceil(32);
                blocks.checked_mul(34)
            }
            Self::Q4_0 => {
                // block_q4_0: 32 elements -> 2 bytes f16 scale + 16 bytes packed = 18 bytes
                let blocks = n_elements.div_ceil(32);
                blocks.checked_mul(18)
            }
            Self::I2S => {
                // BitNet I2_S: 2 bits/weight packed (n/4 bytes) + 32-byte aligned trailing f32 scale
                Some(n_elements / 4 + 32)
            }
            Self::TQ1_0 => {
                let blocks = n_elements.div_ceil(256);
                blocks.checked_mul(54)
            }
            Self::TQ2_0 => {
                let blocks = n_elements.div_ceil(256);
                blocks.checked_mul(66)
            }
            _ => None,
        }
    }
}

#[derive(Debug, Clone)]
pub enum MetadataValue {
    U8(u8),
    I8(i8),
    U16(u16),
    I16(i16),
    U32(u32),
    I32(i32),
    F32(f32),
    Bool(bool),
    String(String),
    Array(Vec<MetadataValue>),
    U64(u64),
    I64(i64),
    F64(f64),
}

impl MetadataValue {
    pub fn as_str(&self) -> Option<&str> {
        match self {
            Self::String(s) => Some(s.as_str()),
            _ => None,
        }
    }

    pub fn as_u64(&self) -> Option<u64> {
        match *self {
            Self::U64(v) => Some(v),
            Self::U32(v) => Some(v as u64),
            Self::U16(v) => Some(v as u64),
            Self::U8(v) => Some(v as u64),
            Self::I64(v) if v >= 0 => Some(v as u64),
            Self::I32(v) if v >= 0 => Some(v as u64),
            _ => None,
        }
    }

    pub fn as_usize(&self) -> Option<usize> {
        self.as_u64().map(|v| v as usize)
    }

    pub fn as_f32(&self) -> Option<f32> {
        match *self {
            Self::F32(v) => Some(v),
            Self::F64(v) => Some(v as f32),
            Self::U32(v) => Some(v as f32),
            Self::I32(v) => Some(v as f32),
            _ => None,
        }
    }

    pub fn as_array(&self) -> Option<&[MetadataValue]> {
        match self {
            Self::Array(v) => Some(v.as_slice()),
            _ => None,
        }
    }
}

#[derive(Debug, Clone)]
pub struct TensorInfo {
    pub name: String,
    pub dims: Vec<usize>,
    pub dtype: GgmlType,
    pub offset: usize,
}

impl TensorInfo {
    #[inline]
    pub fn n_elements(&self) -> usize {
        self.dims.iter().copied().fold(1usize, |acc, d| acc.saturating_mul(d))
    }
}

enum Backing {
    Mmap(Mmap),
    Owned(Vec<u8>),
}

impl Backing {
    #[inline]
    fn as_slice(&self) -> &[u8] {
        match self {
            Self::Mmap(m) => m.as_slice(),
            Self::Owned(v) => v.as_slice(),
        }
    }
}

/// Zero-copy GGUF v2/v3 file reader backed by POSIX `mmap` (or owned bytes for tests).
pub struct GgufFile {
    backing: Backing,
    pub version: u32,
    pub alignment: usize,
    pub data_offset: usize,
    pub metadata: HashMap<String, MetadataValue>,
    pub tensors: HashMap<String, TensorInfo>,
}

impl GgufFile {
    pub fn open<P: AsRef<Path>>(path: P) -> Result<Self> {
        let file = File::open(path)?;
        let mmap = Mmap::from_file(&file)?;
        Self::parse(Backing::Mmap(mmap))
    }

    pub fn from_bytes(bytes: Vec<u8>) -> Result<Self> {
        Self::parse(Backing::Owned(bytes))
    }

    fn parse(backing: Backing) -> Result<Self> {
        let data = backing.as_slice();
        let mut cursor = Cursor::new(data);

        let magic = cursor.read_u32()?;
        if magic != GGUF_MAGIC {
            return Err(BitNetError::InvalidGguf(format!(
                "bad magic 0x{magic:08x}, expected GGUF"
            )));
        }

        let version = cursor.read_u32()?;
        if version != 2 && version != 3 {
            return Err(BitNetError::InvalidGguf(format!(
                "unsupported GGUF version {version} (expected 2 or 3)"
            )));
        }

        let tensor_count = cursor.read_u64()? as usize;
        let kv_count = cursor.read_u64()? as usize;

        let mut metadata = HashMap::with_capacity(kv_count.min(256));
        for _ in 0..kv_count {
            let key = cursor.read_string()?;
            let value_type = cursor.read_u32()?;
            let value = cursor.read_value(value_type)?;
            metadata.insert(key, value);
        }

        let alignment = metadata
            .get("general.alignment")
            .and_then(MetadataValue::as_usize)
            .filter(|&a| a > 0)
            .unwrap_or(GGUF_DEFAULT_ALIGNMENT);

        let mut tensors = HashMap::with_capacity(tensor_count.min(1024));
        for _ in 0..tensor_count {
            let name = cursor.read_string()?;
            let n_dims = cursor.read_u32()? as usize;
            let mut dims = Vec::with_capacity(n_dims);
            for _ in 0..n_dims {
                dims.push(cursor.read_u64()? as usize);
            }
            let dtype = GgmlType::from(cursor.read_u32()?);
            let offset = cursor.read_u64()? as usize;
            tensors.insert(
                name.clone(),
                TensorInfo {
                    name,
                    dims,
                    dtype,
                    offset,
                },
            );
        }

        let rem = cursor.pos % alignment;
        let data_offset = if rem == 0 {
            cursor.pos
        } else {
            cursor.pos + (alignment - rem)
        };

        Ok(Self {
            backing,
            version,
            alignment,
            data_offset,
            metadata,
            tensors,
        })
    }

    #[inline]
    pub fn architecture(&self) -> Option<&str> {
        self.metadata
            .get("general.architecture")
            .and_then(MetadataValue::as_str)
    }

    #[inline]
    pub fn model_name(&self) -> Option<&str> {
        self.metadata.get("general.name").and_then(MetadataValue::as_str)
    }

    #[inline]
    pub fn chat_template(&self) -> Option<&str> {
        self.metadata
            .get("tokenizer.chat_template")
            .and_then(MetadataValue::as_str)
    }

    pub fn tensor_bytes(&self, info: &TensorInfo) -> Result<&[u8]> {
        let start = self
            .data_offset
            .checked_add(info.offset)
            .ok_or_else(|| BitNetError::InvalidGguf("tensor offset overflow".into()))?;
        let n_elems = info.n_elements();
        let len = info
            .dtype
            .byte_size(n_elems)
            .ok_or(BitNetError::UnsupportedTensorType {
                name: info.name.clone(),
                dtype: info.dtype.as_u32(),
            })?;
        let end = start
            .checked_add(len)
            .ok_or_else(|| BitNetError::InvalidGguf("tensor end overflow".into()))?;
        let all = self.backing.as_slice();
        if end > all.len() {
            return Err(BitNetError::InvalidGguf(format!(
                "tensor '{}' out of bounds ({end} > {})",
                info.name,
                all.len()
            )));
        }
        Ok(&all[start..end])
    }

    pub fn get_tensor(&self, name: &str) -> Result<(&TensorInfo, &[u8])> {
        let info = self
            .tensors
            .get(name)
            .ok_or_else(|| BitNetError::MissingTensor(name.to_string()))?;
        let bytes = self.tensor_bytes(info)?;
        Ok((info, bytes))
    }

    pub fn meta_usize(&self, key: &str) -> Option<usize> {
        self.metadata.get(key).and_then(MetadataValue::as_usize)
    }

    pub fn meta_f32(&self, key: &str) -> Option<f32> {
        self.metadata.get(key).and_then(MetadataValue::as_f32)
    }

    pub fn meta_str(&self, key: &str) -> Option<&str> {
        self.metadata.get(key).and_then(MetadataValue::as_str)
    }
}

struct Cursor<'a> {
    bytes: &'a [u8],
    pos: usize,
}

impl<'a> Cursor<'a> {
    #[inline]
    fn new(bytes: &'a [u8]) -> Self {
        Self { bytes, pos: 0 }
    }

    #[inline]
    fn take(&mut self, n: usize) -> Result<&'a [u8]> {
        let end = self
            .pos
            .checked_add(n)
            .ok_or_else(|| BitNetError::InvalidGguf("cursor overflow".into()))?;
        if end > self.bytes.len() {
            return Err(BitNetError::InvalidGguf("unexpected end of file".into()));
        }
        let slice = &self.bytes[self.pos..end];
        self.pos = end;
        Ok(slice)
    }

    #[inline]
    fn read_u8(&mut self) -> Result<u8> {
        Ok(self.take(1)?[0])
    }

    #[inline]
    fn read_i8(&mut self) -> Result<i8> {
        Ok(self.take(1)?[0] as i8)
    }

    #[inline]
    fn read_u16(&mut self) -> Result<u16> {
        let b = self.take(2)?;
        Ok(u16::from_le_bytes([b[0], b[1]]))
    }

    #[inline]
    fn read_i16(&mut self) -> Result<i16> {
        let b = self.take(2)?;
        Ok(i16::from_le_bytes([b[0], b[1]]))
    }

    #[inline]
    fn read_u32(&mut self) -> Result<u32> {
        let b = self.take(4)?;
        Ok(u32::from_le_bytes([b[0], b[1], b[2], b[3]]))
    }

    #[inline]
    fn read_i32(&mut self) -> Result<i32> {
        let b = self.take(4)?;
        Ok(i32::from_le_bytes([b[0], b[1], b[2], b[3]]))
    }

    #[inline]
    fn read_u64(&mut self) -> Result<u64> {
        let b = self.take(8)?;
        Ok(u64::from_le_bytes([
            b[0], b[1], b[2], b[3], b[4], b[5], b[6], b[7],
        ]))
    }

    #[inline]
    fn read_i64(&mut self) -> Result<i64> {
        let b = self.take(8)?;
        Ok(i64::from_le_bytes([
            b[0], b[1], b[2], b[3], b[4], b[5], b[6], b[7],
        ]))
    }

    #[inline]
    fn read_f32(&mut self) -> Result<f32> {
        Ok(f32::from_bits(self.read_u32()?))
    }

    #[inline]
    fn read_f64(&mut self) -> Result<f64> {
        Ok(f64::from_bits(self.read_u64()?))
    }

    fn read_string(&mut self) -> Result<String> {
        let len = self.read_u64()? as usize;
        let raw = self.take(len)?;
        Ok(String::from_utf8_lossy(raw).into_owned())
    }

    fn read_value(&mut self, value_type: u32) -> Result<MetadataValue> {
        match value_type {
            0 => Ok(MetadataValue::U8(self.read_u8()?)),
            1 => Ok(MetadataValue::I8(self.read_i8()?)),
            2 => Ok(MetadataValue::U16(self.read_u16()?)),
            3 => Ok(MetadataValue::I16(self.read_i16()?)),
            4 => Ok(MetadataValue::U32(self.read_u32()?)),
            5 => Ok(MetadataValue::I32(self.read_i32()?)),
            6 => Ok(MetadataValue::F32(self.read_f32()?)),
            7 => Ok(MetadataValue::Bool(self.read_u8()? != 0)),
            8 => Ok(MetadataValue::String(self.read_string()?)),
            9 => {
                let elem_type = self.read_u32()?;
                let count = self.read_u64()? as usize;
                let mut arr = Vec::with_capacity(count.min(4096));
                for _ in 0..count {
                    arr.push(self.read_value(elem_type)?);
                }
                Ok(MetadataValue::Array(arr))
            }
            10 => Ok(MetadataValue::U64(self.read_u64()?)),
            11 => Ok(MetadataValue::I64(self.read_i64()?)),
            12 => Ok(MetadataValue::F64(self.read_f64()?)),
            other => Err(BitNetError::InvalidGguf(format!(
                "unknown metadata value type {other}"
            ))),
        }
    }
}
