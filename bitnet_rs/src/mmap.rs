use std::fs::File;
use std::ops::Deref;
use std::os::unix::io::AsRawFd;
use std::ptr::NonNull;
use std::slice;

use crate::error::{BitNetError, Result};

const PROT_READ: i32 = 1;
const MAP_PRIVATE: i32 = 2;
const MAP_FAILED: *mut u8 = !0usize as *mut u8;

unsafe extern "C" {
    fn mmap(addr: *mut u8, len: usize, prot: i32, flags: i32, fd: i32, offset: i64) -> *mut u8;
    fn munmap(addr: *mut u8, len: usize) -> i32;
}

/// Zero-dependency read-only POSIX memory mapping for zero-copy GGUF model loading.
pub struct Mmap {
    ptr: NonNull<u8>,
    len: usize,
}

unsafe impl Send for Mmap {}
unsafe impl Sync for Mmap {}

impl Mmap {
    pub fn from_file(file: &File) -> Result<Self> {
        let len = file.metadata()?.len() as usize;
        if len == 0 {
            return Err(BitNetError::InvalidGguf("model file is empty".into()));
        }
        let raw = unsafe { mmap(std::ptr::null_mut(), len, PROT_READ, MAP_PRIVATE, file.as_raw_fd(), 0) };
        if raw == MAP_FAILED || raw.is_null() {
            return Err(BitNetError::Io(std::io::Error::last_os_error()));
        }
        let ptr = NonNull::new(raw)
            .ok_or_else(|| BitNetError::InvalidGguf("mmap returned null pointer".into()))?;
        Ok(Self { ptr, len })
    }

    #[inline]
    pub fn as_slice(&self) -> &[u8] {
        unsafe { slice::from_raw_parts(self.ptr.as_ptr(), self.len) }
    }
}

impl Deref for Mmap {
    type Target = [u8];

    #[inline]
    fn deref(&self) -> &Self::Target {
        self.as_slice()
    }
}

impl Drop for Mmap {
    fn drop(&mut self) {
        unsafe {
            let _ = munmap(self.ptr.as_ptr(), self.len);
        }
    }
}
