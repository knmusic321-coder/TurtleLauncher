use std::ffi::{CStr, CString};
use std::fs::File;
use std::io::{Read, Seek, SeekFrom};
use std::os::raw::{c_char, c_void};
use std::path::Path;

const BLOCK_BYTES: usize = 16 * 1024;
// JNI's JNIEnv* is a pointer to the function-table pointer in the native ABI.
type RawEnv = *mut *const *const c_void;
type JObject = *mut c_void;

unsafe fn jni_function<T: Copy>(env: RawEnv, index: usize) -> T {
    let table = *env;
    let address = *table.add(index);
    std::mem::transmute_copy(&address)
}

/// JNI entry point used only by the opt-in mod-scan cache on supported Android ABIs.
#[no_mangle]
pub unsafe extern "system" fn Java_com_endiq_turtlelauncher_feature_mod_RustModFingerprintNative_fingerprintNative(
    env: RawEnv,
    _class: JObject,
    path: JObject,
) -> JObject {
    // JNI table indices from the stable JNI 1.6 interface: GetStringUTFChars=169,
    // ReleaseStringUTFChars=170, NewStringUTF=167.
    let get_chars: unsafe extern "system" fn(RawEnv, JObject, *mut u8) -> *const c_char =
        jni_function(env, 169);
    let release_chars: unsafe extern "system" fn(RawEnv, JObject, *const c_char) =
        jni_function(env, 170);
    let new_string: unsafe extern "system" fn(RawEnv, *const c_char) -> JObject =
        jni_function(env, 167);

    let chars = get_chars(env, path, std::ptr::null_mut());
    if chars.is_null() {
        return std::ptr::null_mut();
    }
    let path_text = CStr::from_ptr(chars).to_string_lossy().into_owned();
    release_chars(env, path, chars);
    let output = fingerprint_file(Path::new(&path_text))
        .map(|value| format!("{value:016x}"))
        .unwrap_or_default();
    let Ok(output) = CString::new(output) else {
        return std::ptr::null_mut();
    };
    new_string(env, output.as_ptr())
}


/// Fast, non-cryptographic fingerprint of file size and its first/last 16 KiB.
/// This is only a best-effort local cache key, never an integrity or security check.
fn fingerprint_file(path: &Path) -> std::io::Result<u64> {
    let mut file = File::open(path)?;
    let length = file.metadata()?.len();
    let mut hash = 0xcbf29ce484222325_u64;
    for byte in length.to_le_bytes() {
        hash_byte(&mut hash, byte);
    }

    let head_size = length.min(BLOCK_BYTES as u64) as usize;
    let mut block = vec![0; head_size];
    file.seek(SeekFrom::Start(0))?;
    file.read_exact(&mut block)?;
    for byte in block {
        hash_byte(&mut hash, byte);
    }

    if length > BLOCK_BYTES as u64 {
        let tail_size = (length - BLOCK_BYTES as u64).min(BLOCK_BYTES as u64) as usize;
        let mut tail = vec![0; tail_size];
        file.seek(SeekFrom::End(-(tail_size as i64)))?;
        file.read_exact(&mut tail)?;
        for byte in tail {
            hash_byte(&mut hash, byte);
        }
    }
    Ok(hash)
}

#[inline]
fn hash_byte(hash: &mut u64, byte: u8) {
    *hash ^= u64::from(byte);
    *hash = hash.wrapping_mul(0x100000001b3);
}

#[cfg(test)]
mod tests {
    use super::fingerprint_file;
    use std::fs;
    use std::time::{SystemTime, UNIX_EPOCH};

    #[test]
    fn fingerprint_is_stable_and_changes_when_sampled_content_changes() {
        let path = std::env::temp_dir().join(format!(
            "turtle-rust-fingerprint-{}-{}",
            std::process::id(),
            SystemTime::now().duration_since(UNIX_EPOCH).unwrap().as_nanos()
        ));
        fs::write(&path, b"first version").unwrap();
        let first = fingerprint_file(&path).unwrap();
        assert_eq!(first, fingerprint_file(&path).unwrap());
        fs::write(&path, b"other version").unwrap();
        assert_ne!(first, fingerprint_file(&path).unwrap());
        fs::remove_file(path).unwrap();
    }
}
