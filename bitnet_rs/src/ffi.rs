//! Zero-dependency Android JNI bridge exporting the exact `BitNetEngine` native contract.
//! Only the minimal `JNINativeInterface` slots used by this engine are declared.

#![allow(non_snake_case, clippy::missing_safety_doc)]

use std::ffi::{CStr, CString, c_char, c_void};
use std::sync::Mutex;
use std::sync::atomic::{AtomicBool, Ordering};
use std::time::Instant;

use crate::sampler::SamplerConfig;
use crate::{EngineState, json_escape};

static ENGINE: Mutex<Option<EngineState>> = Mutex::new(None);
static STOP_FLAG: AtomicBool = AtomicBool::new(false);

pub type JniEnv = *const *const JniNativeInterface;
pub type JObject = *mut c_void;
pub type JClass = *mut c_void;
pub type JString = *mut c_void;
pub type JByteArray = *mut c_void;
pub type JMethodId = *mut c_void;
pub type JInt = i32;
pub type JFloat = f32;
pub type JBoolean = u8;
pub type JSize = i32;
pub type JByte = i8;

#[repr(C)]
pub struct JniNativeInterface {
    _pad0: [*const c_void; 31],
    get_object_class: unsafe extern "C" fn(JniEnv, JObject) -> JClass, // 31
    _pad1: [*const c_void; 1],
    get_method_id: unsafe extern "C" fn(JniEnv, JClass, *const c_char, *const c_char) -> JMethodId, // 33
    _pad2: [*const c_void; 27],
    call_void_method: unsafe extern "C" fn(JniEnv, JObject, JMethodId, ...), // 61
    _pad3: [*const c_void; 105],
    new_string_utf: unsafe extern "C" fn(JniEnv, *const c_char) -> JString, // 167
    _pad4: [*const c_void; 1],
    get_string_utf_chars: unsafe extern "C" fn(JniEnv, JString, *mut JBoolean) -> *const c_char, // 169
    release_string_utf_chars: unsafe extern "C" fn(JniEnv, JString, *const c_char), // 170
    _pad5: [*const c_void; 5],
    new_byte_array: unsafe extern "C" fn(JniEnv, JSize) -> JByteArray, // 176
    _pad6: [*const c_void; 31],
    set_byte_array_region: unsafe extern "C" fn(JniEnv, JByteArray, JSize, JSize, *const JByte), // 208
    _pad7: [*const c_void; 19],
    exception_check: unsafe extern "C" fn(JniEnv) -> JBoolean, // 228
    _pad8: [*const c_void; 1],
    delete_local_ref: unsafe extern "C" fn(JniEnv, JObject), // 23
}

#[inline]
unsafe fn to_jstring(env: JniEnv, s: &str) -> JString {
    unsafe {
        let c = CString::new(s).unwrap_or_else(|_| CString::new("").unwrap());
        ((**env).new_string_utf)(env, c.as_ptr())
    }
}

#[inline]
unsafe fn from_jstring(env: JniEnv, js: JString) -> String {
    if js.is_null() {
        return String::new();
    }
    unsafe {
        let ptr = ((**env).get_string_utf_chars)(env, js, std::ptr::null_mut());
        if ptr.is_null() {
            return String::new();
        }
        let s = CStr::from_ptr(ptr).to_string_lossy().into_owned();
        ((**env).release_string_utf_chars)(env, js, ptr);
        s
    }
}

#[unsafe(no_mangle)]
pub unsafe extern "C" fn Java_com_bitnet_mobile_data_BitNetEngine_nativeInit(
    _env: JniEnv,
    _thiz: JObject,
) -> JInt {
    0
}

#[unsafe(no_mangle)]
pub unsafe extern "C" fn Java_com_bitnet_mobile_data_BitNetEngine_nativeLoadModel(
    env: JniEnv,
    _thiz: JObject,
    jpath: JString,
    n_ctx: JInt,
    _n_threads: JInt,
    _n_batch: JInt,
    _use_mmap: JBoolean,
    temp: JFloat,
    top_p: JFloat,
    top_k: JInt,
    repeat_penalty: JFloat,
) -> JString {
    STOP_FLAG.store(false, Ordering::Relaxed);
    let path = unsafe { from_jstring(env, jpath) };
    let cfg = SamplerConfig {
        temperature: temp.max(0.0),
        top_p: top_p.clamp(0.05, 1.0),
        top_k: top_k.max(0) as usize,
        repeat_penalty: repeat_penalty.max(1.0),
        ..Default::default()
    };

    match EngineState::load(&path, n_ctx.max(256) as usize, cfg) {
        Ok(state) => {
            if let Ok(mut guard) = ENGINE.lock() {
                *guard = Some(state);
            }
            unsafe { to_jstring(env, "") }
        }
        Err(e) => {
            let msg = format!("تعذّر تحميل نموذج BitNet b1.58: {e}");
            unsafe { to_jstring(env, &msg) }
        }
    }
}

#[unsafe(no_mangle)]
pub unsafe extern "C" fn Java_com_bitnet_mobile_data_BitNetEngine_nativeUpdateSampler(
    _env: JniEnv,
    _thiz: JObject,
    temp: JFloat,
    top_p: JFloat,
    top_k: JInt,
    repeat_penalty: JFloat,
) {
    if let Ok(mut guard) = ENGINE.lock()
        && let Some(engine) = guard.as_mut()
    {
        engine.sampler.update_config(SamplerConfig {
            temperature: temp.max(0.0),
            top_p: top_p.clamp(0.05, 1.0),
            top_k: top_k.max(0) as usize,
            repeat_penalty: repeat_penalty.max(1.0),
            ..Default::default()
        });
    }
}

#[unsafe(no_mangle)]
pub unsafe extern "C" fn Java_com_bitnet_mobile_data_BitNetEngine_nativeGetLoadedModelInfo(
    env: JniEnv,
    _thiz: JObject,
) -> JString {
    let json = if let Ok(guard) = ENGINE.lock() {
        guard
            .as_ref()
            .map(EngineState::model_info_json)
            .unwrap_or_else(|| "{}".into())
    } else {
        "{}".into()
    };
    unsafe { to_jstring(env, &json) }
}

#[unsafe(no_mangle)]
pub unsafe extern "C" fn Java_com_bitnet_mobile_data_BitNetEngine_nativeSystemInfo(
    env: JniEnv,
    _thiz: JObject,
) -> JString {
    #[cfg(target_arch = "aarch64")]
    let info = "BitNet-RS v1.0.0 | Pure Rust 2024 | ARM64 NEON I2_S | Zero C/C++ deps";
    #[cfg(not(target_arch = "aarch64"))]
    let info = "BitNet-RS v1.0.0 | Pure Rust 2024 | Scalar I2_S | Zero C/C++ deps";
    unsafe { to_jstring(env, info) }
}

#[unsafe(no_mangle)]
pub unsafe extern "C" fn Java_com_bitnet_mobile_data_BitNetEngine_nativeResetChat(
    env: JniEnv,
    _thiz: JObject,
    jsystem_prompt: JString,
    _use_chat_template: JBoolean,
) -> JInt {
    STOP_FLAG.store(false, Ordering::Relaxed);
    let sp = unsafe { from_jstring(env, jsystem_prompt) };
    if let Ok(mut guard) = ENGINE.lock()
        && let Some(engine) = guard.as_mut()
    {
        return engine
            .reset_chat(&sp, &STOP_FLAG)
            .map(|n| n as JInt)
            .unwrap_or(-1);
    }
    -1
}

#[unsafe(no_mangle)]
pub unsafe extern "C" fn Java_com_bitnet_mobile_data_BitNetEngine_nativeGenerateResponse(
    env: JniEnv,
    _thiz: JObject,
    juser_prompt: JString,
    n_predict: JInt,
    _use_chat_template: JBoolean,
    callback: JObject,
) -> JString {
    STOP_FLAG.store(false, Ordering::Relaxed);
    let prompt = unsafe { from_jstring(env, juser_prompt) };

    let (cb_class, on_token) = unsafe {
        let cls = ((**env).get_object_class)(env, callback);
        let name = c"onToken";
        let sig = c"([B)V";
        let mid = ((**env).get_method_id)(env, cls, name.as_ptr(), sig.as_ptr());
        ((**env).delete_local_ref)(env, cls);
        (cls, mid)
    };
    let _ = cb_class;
    if on_token.is_null() {
        return unsafe { to_jstring(env, "{\"error\":\"تعذّر ربط البث المباشر.\"}") };
    }

    let result = if let Ok(mut guard) = ENGINE.lock() {
        if let Some(engine) = guard.as_mut() {
            engine.generate(&prompt, n_predict.max(1) as usize, &STOP_FLAG, |bytes| {
                unsafe {
                    let arr = ((**env).new_byte_array)(env, bytes.len() as JSize);
                    if !arr.is_null() {
                        ((**env).set_byte_array_region)(
                            env,
                            arr,
                            0,
                            bytes.len() as JSize,
                            bytes.as_ptr() as *const JByte,
                        );
                        ((**env).call_void_method)(env, callback, on_token, arr);
                        ((**env).delete_local_ref)(env, arr);
                    }
                    if ((**env).exception_check)(env) != 0 {
                        STOP_FLAG.store(true, Ordering::Relaxed);
                    }
                }
            })
        } else {
            return unsafe { to_jstring(env, "{\"error\":\"لا يوجد نموذج محمّل حالياً.\"}") };
        }
    } else {
        return unsafe { to_jstring(env, "{\"error\":\"تعذّر قفل المحرك.\"}") };
    };

    match result {
        Ok(stats) => {
            let json = format!(
                "{{\"promptTokens\":{},\"generatedTokens\":{},\"promptMs\":{:.1},\"genMs\":{:.1},\"ctxUsed\":{},\"ctxMax\":{},\"stopped\":{},\"error\":\"\"}}",
                stats.prompt_tokens,
                stats.generated_tokens,
                stats.prompt_ms,
                stats.gen_ms,
                stats.ctx_used,
                stats.ctx_max,
                if stats.stopped { "true" } else { "false" }
            );
            unsafe { to_jstring(env, &json) }
        }
        Err(e) => {
            let json = format!("{{\"error\":\"{}\"}}", json_escape(&e.to_string()));
            unsafe { to_jstring(env, &json) }
        }
    }
}

#[unsafe(no_mangle)]
pub unsafe extern "C" fn Java_com_bitnet_mobile_data_BitNetEngine_nativeRequestStop(
    _env: JniEnv,
    _thiz: JObject,
) {
    STOP_FLAG.store(true, Ordering::Relaxed);
}

#[unsafe(no_mangle)]
pub unsafe extern "C" fn Java_com_bitnet_mobile_data_BitNetEngine_nativeBenchmark(
    env: JniEnv,
    _thiz: JObject,
    n_prompt: JInt,
    n_gen: JInt,
    n_threads: JInt,
) -> JString {
    STOP_FLAG.store(false, Ordering::Relaxed);
    let pp = n_prompt.clamp(8, 256) as usize;
    let tg = n_gen.clamp(4, 64) as usize;

    let res = if let Ok(guard) = ENGINE.lock() {
        if let Some(engine) = guard.as_ref() {
            let kv_dim = engine.model.config.n_kv_heads * engine.model.config.head_dim;
            let mut kv = crate::model::KvCache::new(engine.model.config.n_layers, pp + tg + 8, kv_dim);
            let mut logits = vec![0.0f32; engine.model.config.vocab_size];

            let t0 = Instant::now();
            for i in 0..pp {
                if engine.model.forward(1, i, &mut kv, &mut logits).is_err() {
                    break;
                }
            }
            let pp_s = t0.elapsed().as_secs_f64().max(0.0001);

            let t1 = Instant::now();
            for i in 0..tg {
                if STOP_FLAG.load(Ordering::Relaxed) {
                    break;
                }
                if engine.model.forward(1, pp + i, &mut kv, &mut logits).is_err() {
                    break;
                }
            }
            let tg_s = t1.elapsed().as_secs_f64().max(0.0001);

            let pp_tps = pp as f64 / pp_s;
            let tg_tps = tg as f64 / tg_s;
            format!(
                "{{\"modelDesc\":\"{}\",\"sizeGiB\":0.0,\"paramsB\":0.0,\"ppTokens\":{pp},\"tgTokens\":{tg},\"threads\":{n_threads},\"ppTps\":{pp_tps:.2},\"tgTps\":{tg_tps:.2},\"ppMs\":{:.1},\"tgMs\":{:.1},\"error\":\"\"}}",
                json_escape(&engine.model.config.model_name),
                pp_s * 1000.0,
                tg_s * 1000.0
            )
        } else {
            "{\"error\":\"شغّل نموذجاً أولاً.\"}".into()
        }
    } else {
        "{\"error\":\"تعذّر قفل المحرك.\"}".into()
    };

    unsafe { to_jstring(env, &res) }
}

#[unsafe(no_mangle)]
pub unsafe extern "C" fn Java_com_bitnet_mobile_data_BitNetEngine_nativeUnload(
    _env: JniEnv,
    _thiz: JObject,
) {
    STOP_FLAG.store(true, Ordering::Relaxed);
    if let Ok(mut guard) = ENGINE.lock() {
        *guard = None;
    }
}

#[unsafe(no_mangle)]
pub unsafe extern "C" fn Java_com_bitnet_mobile_data_BitNetEngine_nativeShutdown(
    _env: JniEnv,
    _thiz: JObject,
) {
    STOP_FLAG.store(true, Ordering::Relaxed);
    if let Ok(mut guard) = ENGINE.lock() {
        *guard = None;
    }
}
