use std::fmt;

#[derive(Debug)]
pub enum BitNetError {
    Io(std::io::Error),
    InvalidGguf(String),
    UnsupportedModel(String),
    UnsupportedTensorType { name: String, dtype: u32 },
    MissingMetadata(String),
    MissingTensor(String),
    InvalidShape(String),
    Runtime(String),
}

impl fmt::Display for BitNetError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self {
            Self::Io(e) => write!(f, "I/O error: {e}"),
            Self::InvalidGguf(msg) => write!(f, "Invalid GGUF: {msg}"),
            Self::UnsupportedModel(msg) => write!(f, "Unsupported model: {msg}"),
            Self::UnsupportedTensorType { name, dtype } => {
                write!(f, "Unsupported tensor dtype {dtype} for '{name}'")
            }
            Self::MissingMetadata(key) => write!(f, "Missing GGUF metadata key: {key}"),
            Self::MissingTensor(name) => write!(f, "Missing GGUF tensor: {name}"),
            Self::InvalidShape(msg) => write!(f, "Invalid tensor shape: {msg}"),
            Self::Runtime(msg) => write!(f, "Runtime error: {msg}"),
        }
    }
}

impl std::error::Error for BitNetError {}

impl From<std::io::Error> for BitNetError {
    fn from(value: std::io::Error) -> Self {
        Self::Io(value)
    }
}

pub type Result<T> = std::result::Result<T, BitNetError>;
