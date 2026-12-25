#include <android/log.h>
#include <jni.h>

#include <algorithm>
#include <atomic>
#include <cmath>
#include <cstdint>
#include <iomanip>
#include <mutex>
#include <sstream>
#include <string>
#include <unistd.h>
#include <vector>

#include "chat.h"
#include "common.h"
#include "ggml.h"
#include "llama.h"
#include "sampling.h"

#define LOG_TAG "BitNetJNI"
#define LOGi(...) __android_log_print(ANDROID_LOG_INFO,  LOG_TAG, __VA_ARGS__)
#define LOGw(...) __android_log_print(ANDROID_LOG_WARN,  LOG_TAG, __VA_ARGS__)
#define LOGe(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

std::mutex g_mutex;
std::atomic<bool> g_stop_flag{false};
std::atomic<bool> g_backend_initialized{false};

llama_model * g_model = nullptr;
llama_context * g_context = nullptr;
llama_batch g_batch = {};
bool g_batch_allocated = false;
common_chat_templates_ptr g_chat_templates;
common_sampler * g_sampler = nullptr;

std::vector<common_chat_msg> g_chat_msgs;
llama_pos g_system_prompt_pos = 0;
llama_pos g_current_pos = 0;
int g_ctx_size = 2048;
int g_batch_size = 256;
int g_n_threads = 4;
constexpr int OVERFLOW_HEADROOM = 8;

void android_log_callback(ggml_log_level level, const char * text, void * /*user_data*/) {
    if (!text) return;
    switch (level) {
        case GGML_LOG_LEVEL_ERROR:
            __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, "%s", text);
            break;
        case GGML_LOG_LEVEL_WARN:
            __android_log_print(ANDROID_LOG_WARN, LOG_TAG, "%s", text);
            break;
        default:
            __android_log_print(ANDROID_LOG_INFO, LOG_TAG, "%s", text);
            break;
    }
}

std::string json_escape(const std::string & input) {
    std::ostringstream o;
    for (unsigned char c : input) {
        switch (c) {
            case '"':  o << "\\\""; break;
            case '\\': o << "\\\\"; break;
            case '\b': o << "\\b";  break;
            case '\f': o << "\\f";  break;
            case '\n': o << "\\n";  break;
            case '\r': o << "\\r";  break;
            case '\t': o << "\\t";  break;
            default:
                if (c < 0x20) {
                    o << "\\u" << std::hex << std::setw(4) << std::setfill('0') << static_cast<int>(c) << std::dec;
                } else {
                    o << static_cast<char>(c);
                }
        }
    }
    return o.str();
}

// Returns the number of leading bytes that form complete UTF-8 code points.
size_t valid_utf8_prefix_len(const std::string & s) {
    const size_t len = s.size();
    size_t i = 0;
    while (i < len) {
        const unsigned char b = static_cast<unsigned char>(s[i]);
        size_t need = 0;
        if ((b & 0x80) == 0x00) {
            need = 1;
        } else if ((b & 0xE0) == 0xC0) {
            need = 2;
        } else if ((b & 0xF0) == 0xE0) {
            need = 3;
        } else if ((b & 0xF8) == 0xF0) {
            need = 4;
        } else {
            // Invalid leading byte — advance one byte so we don't stall forever.
            i += 1;
            continue;
        }
        if (i + need > len) {
            break;
        }
        bool valid_cont = true;
        for (size_t j = 1; j < need; ++j) {
            if ((static_cast<unsigned char>(s[i + j]) & 0xC0) != 0x80) {
                valid_cont = false;
                break;
            }
        }
        if (!valid_cont) {
            i += 1;
            continue;
        }
        i += need;
    }
    return i;
}

void release_loaded_locked() {
    g_chat_msgs.clear();
    g_system_prompt_pos = 0;
    g_current_pos = 0;

    if (g_sampler) {
        common_sampler_free(g_sampler);
        g_sampler = nullptr;
    }
    g_chat_templates.reset();
    if (g_batch_allocated) {
        llama_batch_free(g_batch);
        g_batch = {};
        g_batch_allocated = false;
    }
    if (g_context) {
        llama_free(g_context);
        g_context = nullptr;
    }
    if (g_model) {
        llama_model_free(g_model);
        g_model = nullptr;
    }
}

common_sampler * create_sampler(float temp, float top_p, int top_k, float repeat_penalty) {
    common_params_sampling sparams;
    sparams.temp = std::max(0.0f, temp);
    sparams.top_p = std::clamp(top_p, 0.05f, 1.0f);
    sparams.top_k = top_k;
    sparams.penalty_repeat = std::max(1.0f, repeat_penalty);
    return common_sampler_init(g_model, sparams);
}

void reset_kv_and_state_locked(bool clear_kv) {
    g_chat_msgs.clear();
    g_system_prompt_pos = 0;
    g_current_pos = 0;
    if (clear_kv && g_context) {
        llama_memory_clear(llama_get_memory(g_context), false);
    }
    if (g_sampler) {
        common_sampler_reset(g_sampler);
    }
}

void shift_context_locked() {
    if (!g_context) return;
    const llama_pos keep_start = g_system_prompt_pos;
    const llama_pos available = g_current_pos - keep_start;
    if (available <= 4) {
        // Fallback: clear everything after system prompt if window is tiny
        llama_memory_seq_rm(llama_get_memory(g_context), 0, keep_start, -1);
        g_current_pos = keep_start;
        return;
    }
    const llama_pos n_discard = std::max<llama_pos>(1, available / 2);
    LOGw("Context full (%d/%d). Shifting out %d tokens.", g_current_pos, g_ctx_size, n_discard);
    llama_memory_seq_rm(llama_get_memory(g_context), 0, keep_start, keep_start + n_discard);
    llama_memory_seq_add(llama_get_memory(g_context), 0, keep_start + n_discard, g_current_pos, -n_discard);
    g_current_pos -= n_discard;
}

bool decode_tokens_in_batches_locked(
        const llama_tokens & tokens,
        bool compute_last_logit) {
    if (!g_context || !g_batch_allocated) return false;
    const int n_tokens = static_cast<int>(tokens.size());
    for (int i = 0; i < n_tokens; i += g_batch_size) {
        if (g_stop_flag.load(std::memory_order_relaxed)) {
            return false;
        }
        const int cur = std::min(n_tokens - i, g_batch_size);
        if (g_current_pos + cur >= g_ctx_size - OVERFLOW_HEADROOM) {
            shift_context_locked();
        }
        common_batch_clear(g_batch);
        for (int j = 0; j < cur; ++j) {
            const bool want_logit = compute_last_logit && (i + j == n_tokens - 1);
            common_batch_add(g_batch, tokens[i + j], g_current_pos + j, {0}, want_logit);
        }
        const int rc = llama_decode(g_context, g_batch);
        if (rc != 0) {
            LOGe("llama_decode failed with code %d", rc);
            return false;
        }
        g_current_pos += cur;
    }
    return true;
}

std::string chat_add_and_format_locked(const std::string & role, const std::string & content, bool add_ass) {
    common_chat_msg msg;
    msg.role = role;
    msg.content = content;
    std::string formatted = common_chat_format_single(
            g_chat_templates.get(), g_chat_msgs, msg, add_ass, /* use_jinja */ false);
    g_chat_msgs.push_back(msg);
    return formatted;
}

std::string get_model_meta_value(const llama_model * model, const char * key) {
    char buf[256];
    const int32_t n = llama_model_meta_val_str(model, key, buf, sizeof(buf));
    if (n <= 0) return "";
    return std::string(buf, std::min<int32_t>(n, static_cast<int32_t>(sizeof(buf) - 1)));
}

int process_system_prompt_locked(const std::string & system_prompt, bool use_chat_template) {
    reset_kv_and_state_locked(true);
    if (system_prompt.empty()) {
        return 0;
    }
    const bool explicit_tpl = g_chat_templates && common_chat_templates_was_explicit(g_chat_templates.get());
    const bool apply_tpl = use_chat_template && explicit_tpl;

    std::string formatted = system_prompt;
    if (apply_tpl) {
        formatted = chat_add_and_format_locked("system", system_prompt, false);
    } else {
        formatted = system_prompt + "\n\n";
    }
    auto tokens = common_tokenize(g_context, formatted, apply_tpl || true, apply_tpl);
    const int max_sys = std::max(16, (g_ctx_size - OVERFLOW_HEADROOM) / 2);
    if (static_cast<int>(tokens.size()) > max_sys) {
        tokens.resize(max_sys);
    }
    if (!decode_tokens_in_batches_locked(tokens, false)) {
        return -1;
    }
    g_system_prompt_pos = g_current_pos;
    return static_cast<int>(tokens.size());
}

void emit_utf8_bytes(JNIEnv * env, jobject callback, jmethodID on_token_method, const std::string & bytes) {
    if (bytes.empty()) return;
    jbyteArray arr = env->NewByteArray(static_cast<jsize>(bytes.size()));
    if (!arr) return;
    env->SetByteArrayRegion(arr, 0, static_cast<jsize>(bytes.size()), reinterpret_cast<const jbyte *>(bytes.data()));
    env->CallVoidMethod(callback, on_token_method, arr);
    env->DeleteLocalRef(arr);
}

} // namespace

extern "C" {

JNIEXPORT jint JNICALL
Java_com_bitnet_mobile_data_BitNetEngine_nativeInit(JNIEnv * /*env*/, jobject /*thiz*/) {
    std::lock_guard<std::mutex> lock(g_mutex);
    if (!g_backend_initialized.load()) {
        llama_log_set(android_log_callback, nullptr);
        llama_backend_init();
        g_backend_initialized.store(true);
        LOGi("BitNet/llama.cpp backend initialized.");
    }
    return 0;
}

JNIEXPORT jstring JNICALL
Java_com_bitnet_mobile_data_BitNetEngine_nativeLoadModel(
        JNIEnv * env,
        jobject /*thiz*/,
        jstring jpath,
        jint n_ctx,
        jint n_threads,
        jint n_batch,
        jboolean use_mmap,
        jfloat temp,
        jfloat top_p,
        jint top_k,
        jfloat repeat_penalty) {
    std::lock_guard<std::mutex> lock(g_mutex);
    g_stop_flag.store(false);

    if (!g_backend_initialized.load()) {
        llama_log_set(android_log_callback, nullptr);
        llama_backend_init();
        g_backend_initialized.store(true);
    }

    release_loaded_locked();

    const char * path = env->GetStringUTFChars(jpath, nullptr);
    if (!path) {
        return env->NewStringUTF("تعذّر قراءة مسار ملف النموذج.");
    }
    std::string model_path(path);
    env->ReleaseStringUTFChars(jpath, path);

    LOGi("Loading GGUF model: %s", model_path.c_str());

    llama_model_params mparams = llama_model_default_params();
    mparams.use_mmap = (use_mmap == JNI_TRUE);
    mparams.n_gpu_layers = 0;

    llama_model * model = llama_model_load_from_file(model_path.c_str(), mparams);
    if (!model) {
        LOGe("Failed to load model: %s", model_path.c_str());
        return env->NewStringUTF("فشل تحميل النموذج. تأكد من سلامة ملف GGUF وتوفر ذاكرة RAM كافية ودعم صيغة التكميم (I2_S أو الصيغ القياسية مثل Q4_K_M / Q4_0 / Q8_0).");
    }

    const int max_cpus = std::max(1, static_cast<int>(sysconf(_SC_NPROCESSORS_ONLN)));
    const int threads = std::clamp(static_cast<int>(n_threads), 1, max_cpus);
    const int trained_ctx = llama_model_n_ctx_train(model);
    const int req_ctx = std::clamp(static_cast<int>(n_ctx), 256, 16384);
    const int final_ctx = (trained_ctx > 0) ? std::min(req_ctx, trained_ctx) : req_ctx;
    const int final_batch = std::clamp(static_cast<int>(n_batch), 32, std::min(512, final_ctx));

    llama_context_params cparams = llama_context_default_params();
    cparams.n_ctx = static_cast<uint32_t>(final_ctx);
    cparams.n_batch = static_cast<uint32_t>(final_batch);
    cparams.n_ubatch = static_cast<uint32_t>(final_batch);
    cparams.n_threads = threads;
    cparams.n_threads_batch = threads;

    llama_context * ctx = llama_init_from_model(model, cparams);
    if (!ctx) {
        llama_model_free(model);
        LOGe("Failed to create llama_context (ctx=%d, threads=%d)", final_ctx, threads);
        return env->NewStringUTF("فشل إنشاء سياق التشغيل (KV Cache). جرّب تقليل حجم السياق (n_ctx) أو إغلاق التطبيقات في الخلفية.");
    }

    g_model = model;
    g_context = ctx;
    g_ctx_size = final_ctx;
    g_batch_size = final_batch;
    g_n_threads = threads;
    g_batch = llama_batch_init(final_batch, 0, 1);
    g_batch_allocated = true;
    g_chat_templates = common_chat_templates_init(g_model, "");
    g_sampler = create_sampler(temp, top_p, top_k, repeat_penalty);

    LOGi("Model loaded successfully. ctx=%d, batch=%d, threads=%d, mmap=%d",
         final_ctx, final_batch, threads, mparams.use_mmap ? 1 : 0);

    return env->NewStringUTF("");
}

JNIEXPORT void JNICALL
Java_com_bitnet_mobile_data_BitNetEngine_nativeUpdateSampler(
        JNIEnv * /*env*/,
        jobject /*thiz*/,
        jfloat temp,
        jfloat top_p,
        jint top_k,
        jfloat repeat_penalty) {
    std::lock_guard<std::mutex> lock(g_mutex);
    if (!g_model) return;
    if (g_sampler) {
        common_sampler_free(g_sampler);
    }
    g_sampler = create_sampler(temp, top_p, top_k, repeat_penalty);
}

JNIEXPORT jstring JNICALL
Java_com_bitnet_mobile_data_BitNetEngine_nativeGetLoadedModelInfo(JNIEnv * env, jobject /*thiz*/) {
    std::lock_guard<std::mutex> lock(g_mutex);
    if (!g_model || !g_context) {
        return env->NewStringUTF("{}");
    }
    char desc[256] = {};
    llama_model_desc(g_model, desc, sizeof(desc));

    const uint64_t size_bytes = llama_model_size(g_model);
    const uint64_t n_params = llama_model_n_params(g_model);
    const int n_ctx_train = llama_model_n_ctx_train(g_model);
    const int n_embd = llama_model_n_embd(g_model);
    const int n_layer = llama_model_n_layer(g_model);
    const int n_vocab = llama_vocab_n_tokens(llama_model_get_vocab(g_model));
    const bool has_tpl = g_chat_templates && common_chat_templates_was_explicit(g_chat_templates.get());
    const std::string arch = get_model_meta_value(g_model, "general.architecture");
    const std::string name = get_model_meta_value(g_model, "general.name");

    std::ostringstream os;
    os << "{"
       << "\"desc\":\"" << json_escape(desc) << "\","
       << "\"name\":\"" << json_escape(name) << "\","
       << "\"arch\":\"" << json_escape(arch) << "\","
       << "\"sizeBytes\":" << size_bytes << ","
       << "\"params\":" << n_params << ","
       << "\"nCtxTrain\":" << n_ctx_train << ","
       << "\"nCtx\":" << g_ctx_size << ","
       << "\"nBatch\":" << g_batch_size << ","
       << "\"nThreads\":" << g_n_threads << ","
       << "\"nEmbd\":" << n_embd << ","
       << "\"nLayer\":" << n_layer << ","
       << "\"nVocab\":" << n_vocab << ","
       << "\"hasChatTemplate\":" << (has_tpl ? "true" : "false")
       << "}";
    return env->NewStringUTF(os.str().c_str());
}

JNIEXPORT jstring JNICALL
Java_com_bitnet_mobile_data_BitNetEngine_nativeSystemInfo(JNIEnv * env, jobject /*thiz*/) {
    std::lock_guard<std::mutex> lock(g_mutex);
    const char * sys = llama_print_system_info();
    std::string result = sys ? std::string(sys) : "";
#if defined(__ARM_NEON)
    result += "\nBitNet ARM64 NEON: ENABLED | GGML_TYPE_I2_S: SUPPORTED (36)";
#endif
#if defined(GGML_BITNET_ARM_TL1)
    result += " | TL1_LUT: ON";
#else
    result += " | TL1_LUT: OFF (I2_S portable mode)";
#endif
    return env->NewStringUTF(result.c_str());
}

JNIEXPORT jint JNICALL
Java_com_bitnet_mobile_data_BitNetEngine_nativeResetChat(
        JNIEnv * env,
        jobject /*thiz*/,
        jstring jsystem_prompt,
        jboolean use_chat_template) {
    std::lock_guard<std::mutex> lock(g_mutex);
    if (!g_model || !g_context) return -1;
    const char * sp = env->GetStringUTFChars(jsystem_prompt, nullptr);
    std::string system_prompt(sp ? sp : "");
    if (sp) env->ReleaseStringUTFChars(jsystem_prompt, sp);
    return process_system_prompt_locked(system_prompt, use_chat_template == JNI_TRUE);
}

JNIEXPORT jstring JNICALL
Java_com_bitnet_mobile_data_BitNetEngine_nativeGenerateResponse(
        JNIEnv * env,
        jobject /*thiz*/,
        jstring juser_prompt,
        jint n_predict,
        jboolean use_chat_template,
        jobject callback) {
    std::lock_guard<std::mutex> lock(g_mutex);
    g_stop_flag.store(false);

    if (!g_model || !g_context || !g_sampler) {
        return env->NewStringUTF("{\"error\":\"لا يوجد نموذج محمّل حالياً.\"}");
    }

    jclass cb_class = env->GetObjectClass(callback);
    jmethodID on_token = env->GetMethodID(cb_class, "onToken", "([B)V");
    env->DeleteLocalRef(cb_class);
    if (!on_token) {
        return env->NewStringUTF("{\"error\":\"تعذّر ربط دالة البث المباشر (Callback).\"}");
    }

    const char * up = env->GetStringUTFChars(juser_prompt, nullptr);
    std::string user_prompt(up ? up : "");
    if (up) env->ReleaseStringUTFChars(juser_prompt, up);

    const bool explicit_tpl = g_chat_templates && common_chat_templates_was_explicit(g_chat_templates.get());
    const bool apply_tpl = (use_chat_template == JNI_TRUE) && explicit_tpl;

    std::string formatted_user;
    if (apply_tpl) {
        formatted_user = chat_add_and_format_locked("user", user_prompt, true);
    } else {
        formatted_user = "المستخدم: " + user_prompt + "\nالمساعد: ";
    }

    const bool add_bos = (g_current_pos == 0);
    auto prompt_tokens = common_tokenize(g_context, formatted_user, add_bos, apply_tpl);
    const int max_prompt_tokens = std::max(16, g_ctx_size - OVERFLOW_HEADROOM - 16);
    if (static_cast<int>(prompt_tokens.size()) > max_prompt_tokens) {
        prompt_tokens.resize(max_prompt_tokens);
    }

    const int64_t t_prompt_start = ggml_time_us();
    if (!decode_tokens_in_batches_locked(prompt_tokens, true)) {
        if (g_stop_flag.load()) {
            return env->NewStringUTF("{\"promptTokens\":0,\"generatedTokens\":0,\"promptMs\":0,\"genMs\":0,\"stopped\":true,\"error\":\"\"}");
        }
        return env->NewStringUTF("{\"error\":\"فشل تحليل النص المدخل داخل المحرك (llama_decode).\"}");
    }
    const int64_t t_prompt_end = ggml_time_us();

    const int max_new = std::clamp(static_cast<int>(n_predict), 1, 4096);
    const llama_vocab * vocab = llama_model_get_vocab(g_model);

    std::string utf8_buffer;
    std::string full_assistant_text;
    int generated = 0;
    bool stopped = false;

    const int64_t t_gen_start = ggml_time_us();
    for (int i = 0; i < max_new; ++i) {
        if (g_stop_flag.load(std::memory_order_relaxed)) {
            stopped = true;
            break;
        }
        if (g_current_pos >= g_ctx_size - OVERFLOW_HEADROOM) {
            shift_context_locked();
        }

        const llama_token new_token = common_sampler_sample(g_sampler, g_context, -1);
        common_sampler_accept(g_sampler, new_token, true);

        if (llama_vocab_is_eog(vocab, new_token)) {
            break;
        }

        const std::string piece = common_token_to_piece(g_context, new_token);
        utf8_buffer += piece;
        full_assistant_text += piece;

        const size_t ready_len = valid_utf8_prefix_len(utf8_buffer);
        if (ready_len > 0) {
            emit_utf8_bytes(env, callback, on_token, utf8_buffer.substr(0, ready_len));
            utf8_buffer.erase(0, ready_len);
        }

        generated++;

        if (i + 1 < max_new) {
            common_batch_clear(g_batch);
            common_batch_add(g_batch, new_token, g_current_pos, {0}, true);
            if (llama_decode(g_context, g_batch) != 0) {
                LOGe("llama_decode failed during token generation at step %d", i);
                break;
            }
            g_current_pos++;
        } else {
            g_current_pos++;
        }

        if (env->ExceptionCheck()) {
            LOGe("JVM exception occurred during token callback");
            stopped = true;
            break;
        }
    }
    const int64_t t_gen_end = ggml_time_us();

    if (!utf8_buffer.empty()) {
        emit_utf8_bytes(env, callback, on_token, utf8_buffer);
        utf8_buffer.clear();
    }

    if (apply_tpl && !full_assistant_text.empty()) {
        common_chat_msg ass_msg;
        ass_msg.role = "assistant";
        ass_msg.content = full_assistant_text;
        g_chat_msgs.push_back(ass_msg);
    }

    const double prompt_ms = static_cast<double>(t_prompt_end - t_prompt_start) / 1000.0;
    const double gen_ms = static_cast<double>(t_gen_end - t_gen_start) / 1000.0;

    std::ostringstream os;
    os << std::fixed << std::setprecision(1)
       << "{"
       << "\"promptTokens\":" << prompt_tokens.size() << ","
       << "\"generatedTokens\":" << generated << ","
       << "\"promptMs\":" << prompt_ms << ","
       << "\"genMs\":" << gen_ms << ","
       << "\"ctxUsed\":" << g_current_pos << ","
       << "\"ctxMax\":" << g_ctx_size << ","
       << "\"stopped\":" << (stopped ? "true" : "false") << ","
       << "\"error\":\"\""
       << "}";
    return env->NewStringUTF(os.str().c_str());
}

JNIEXPORT void JNICALL
Java_com_bitnet_mobile_data_BitNetEngine_nativeRequestStop(JNIEnv * /*env*/, jobject /*thiz*/) {
    g_stop_flag.store(true, std::memory_order_relaxed);
}

JNIEXPORT jstring JNICALL
Java_com_bitnet_mobile_data_BitNetEngine_nativeBenchmark(
        JNIEnv * env,
        jobject /*thiz*/,
        jint n_prompt,
        jint n_gen,
        jint n_threads) {
    std::lock_guard<std::mutex> lock(g_mutex);
    g_stop_flag.store(false);
    if (!g_model) {
        return env->NewStringUTF("{\"error\":\"يرجى تحميل نموذج أولاً قبل بدء اختبار الأداء.\"}");
    }
    const int pp = std::clamp(static_cast<int>(n_prompt), 16, 512);
    const int tg = std::clamp(static_cast<int>(n_gen), 8, 128);
    const int max_cpus = std::max(1, static_cast<int>(sysconf(_SC_NPROCESSORS_ONLN)));
    const int threads = std::clamp(static_cast<int>(n_threads), 1, max_cpus);

    llama_context_params cparams = llama_context_default_params();
    cparams.n_ctx = static_cast<uint32_t>(std::max(pp + tg + 16, 256));
    cparams.n_batch = static_cast<uint32_t>(std::min(pp, 256));
    cparams.n_ubatch = cparams.n_batch;
    cparams.n_threads = threads;
    cparams.n_threads_batch = threads;

    llama_context * bctx = llama_init_from_model(g_model, cparams);
    if (!bctx) {
        return env->NewStringUTF("{\"error\":\"تعذّر إنشاء سياق اختبار الأداء (الذاكرة غير كافية).\"}");
    }
    llama_batch batch = llama_batch_init(static_cast<int>(cparams.n_batch), 0, 1);

    // Prompt processing test
    llama_memory_clear(llama_get_memory(bctx), false);
    const int64_t t_pp0 = ggml_time_us();
    int decoded = 0;
    while (decoded < pp) {
        const int cur = std::min(pp - decoded, static_cast<int>(cparams.n_batch));
        common_batch_clear(batch);
        for (int j = 0; j < cur; ++j) {
            common_batch_add(batch, 1, decoded + j, {0}, (decoded + j == pp - 1));
        }
        if (llama_decode(bctx, batch) != 0) {
            llama_batch_free(batch);
            llama_free(bctx);
            return env->NewStringUTF("{\"error\":\"فشل اختبار معالجة الطلب (Prompt Processing).\"}");
        }
        decoded += cur;
    }
    const int64_t t_pp1 = ggml_time_us();

    // Token generation test
    llama_memory_clear(llama_get_memory(bctx), false);
    const int64_t t_tg0 = ggml_time_us();
    for (int i = 0; i < tg; ++i) {
        if (g_stop_flag.load(std::memory_order_relaxed)) break;
        common_batch_clear(batch);
        common_batch_add(batch, 1, i, {0}, true);
        if (llama_decode(bctx, batch) != 0) {
            llama_batch_free(batch);
            llama_free(bctx);
            return env->NewStringUTF("{\"error\":\"فشل اختبار توليد الرموز (Token Generation).\"}");
        }
    }
    const int64_t t_tg1 = ggml_time_us();

    llama_batch_free(batch);
    llama_free(bctx);

    const double pp_s = std::max(0.0001, static_cast<double>(t_pp1 - t_pp0) / 1e6);
    const double tg_s = std::max(0.0001, static_cast<double>(t_tg1 - t_tg0) / 1e6);
    const double pp_tps = static_cast<double>(pp) / pp_s;
    const double tg_tps = static_cast<double>(tg) / tg_s;

    char desc[256] = {};
    llama_model_desc(g_model, desc, sizeof(desc));
    const double size_gib = static_cast<double>(llama_model_size(g_model)) / (1024.0 * 1024.0 * 1024.0);
    const double params_b = static_cast<double>(llama_model_n_params(g_model)) / 1e9;

    std::ostringstream os;
    os << std::fixed << std::setprecision(2)
       << "{"
       << "\"modelDesc\":\"" << json_escape(desc) << "\","
       << "\"sizeGiB\":" << size_gib << ","
       << "\"paramsB\":" << params_b << ","
       << "\"ppTokens\":" << pp << ","
       << "\"tgTokens\":" << tg << ","
       << "\"threads\":" << threads << ","
       << "\"ppTps\":" << pp_tps << ","
       << "\"tgTps\":" << tg_tps << ","
       << "\"ppMs\":" << (pp_s * 1000.0) << ","
       << "\"tgMs\":" << (tg_s * 1000.0) << ","
       << "\"error\":\"\""
       << "}";
    return env->NewStringUTF(os.str().c_str());
}

JNIEXPORT void JNICALL
Java_com_bitnet_mobile_data_BitNetEngine_nativeUnload(JNIEnv * /*env*/, jobject /*thiz*/) {
    std::lock_guard<std::mutex> lock(g_mutex);
    g_stop_flag.store(true);
    release_loaded_locked();
}

JNIEXPORT void JNICALL
Java_com_bitnet_mobile_data_BitNetEngine_nativeShutdown(JNIEnv * /*env*/, jobject /*thiz*/) {
    std::lock_guard<std::mutex> lock(g_mutex);
    g_stop_flag.store(true);
    release_loaded_locked();
    if (g_backend_initialized.load()) {
        llama_backend_free();
        g_backend_initialized.store(false);
    }
}

} // extern "C"
