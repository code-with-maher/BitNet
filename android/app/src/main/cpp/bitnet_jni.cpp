#include <android/log.h>
#include <jni.h>

#include <algorithm>
#include <atomic>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <iomanip>
#include <mutex>
#include <sstream>
#include <string>
#include <unistd.h>
#include <vector>

#include "ggml.h"
#include "llama.h"

#define LOG_TAG "BitNetJNI"
#define LOGi(...) __android_log_print(ANDROID_LOG_INFO,  LOG_TAG, __VA_ARGS__)
#define LOGw(...) __android_log_print(ANDROID_LOG_WARN,  LOG_TAG, __VA_ARGS__)
#define LOGe(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

struct ChatEntry {
    std::string role;
    std::string content;
};

std::mutex g_mutex;
std::atomic<bool> g_stop_flag{false};
std::atomic<bool> g_backend_initialized{false};

llama_model * g_model = nullptr;
llama_context * g_context = nullptr;
llama_batch g_batch = {};
bool g_batch_allocated = false;
llama_sampler * g_sampler = nullptr;

std::vector<ChatEntry> g_chat_msgs;
std::string g_chat_template;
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

inline void batch_clear(llama_batch & batch) {
    batch.n_tokens = 0;
}

inline void batch_add(llama_batch & batch, llama_token id, llama_pos pos, bool logits) {
    const int i = batch.n_tokens;
    batch.token[i] = id;
    batch.pos[i] = pos;
    batch.n_seq_id[i] = 1;
    batch.seq_id[i][0] = 0;
    batch.logits[i] = logits ? 1 : 0;
    batch.n_tokens = i + 1;
}

std::vector<llama_token> tokenize_text(
        const llama_vocab * vocab,
        const std::string & text,
        bool add_special,
        bool parse_special) {
    if (text.empty()) return {};
    const int32_t est = static_cast<int32_t>(text.size()) + (add_special ? 2 : 0) + 16;
    std::vector<llama_token> tokens(est);
    int32_t n = llama_tokenize(
            vocab,
            text.data(),
            static_cast<int32_t>(text.size()),
            tokens.data(),
            static_cast<int32_t>(tokens.size()),
            add_special,
            parse_special);
    if (n < 0) {
        tokens.resize(static_cast<size_t>(-n));
        n = llama_tokenize(
                vocab,
                text.data(),
                static_cast<int32_t>(text.size()),
                tokens.data(),
                static_cast<int32_t>(tokens.size()),
                add_special,
                parse_special);
    }
    if (n < 0) return {};
    tokens.resize(static_cast<size_t>(n));
    return tokens;
}

std::string token_to_piece(const llama_vocab * vocab, llama_token token) {
    char stack_buf[64];
    int32_t n = llama_token_to_piece(vocab, token, stack_buf, sizeof(stack_buf), 0, false);
    if (n >= 0) {
        return std::string(stack_buf, static_cast<size_t>(n));
    }
    std::string out(static_cast<size_t>(-n), '\0');
    n = llama_token_to_piece(vocab, token, out.data(), static_cast<int32_t>(out.size()), 0, false);
    if (n < 0) return "";
    out.resize(static_cast<size_t>(n));
    return out;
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
            i += 1;
            continue;
        }
        if (i + need > len) break;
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

std::string apply_chat_template_single(
        const std::string & tmpl,
        const std::vector<ChatEntry> & history,
        const ChatEntry & new_msg,
        bool add_ass) {
    if (tmpl.empty()) return "";

    std::vector<llama_chat_message> prev_msgs;
    prev_msgs.reserve(history.size());
    for (const auto & m : history) {
        prev_msgs.push_back({m.role.c_str(), m.content.c_str()});
    }

    auto format_list = [&](const std::vector<llama_chat_message> & msgs, bool add_assistant) -> std::string {
        int32_t cap = 512;
        for (const auto & m : msgs) {
            cap += static_cast<int32_t>(std::strlen(m.content) * 2 + 32);
        }
        std::string buf(static_cast<size_t>(cap), '\0');
        int32_t n = llama_chat_apply_template(
                tmpl.c_str(),
                msgs.data(),
                msgs.size(),
                add_assistant,
                buf.data(),
                static_cast<int32_t>(buf.size()));
        if (n < 0) return "";
        if (n > static_cast<int32_t>(buf.size())) {
            buf.resize(static_cast<size_t>(n));
            n = llama_chat_apply_template(
                    tmpl.c_str(),
                    msgs.data(),
                    msgs.size(),
                    add_assistant,
                    buf.data(),
                    static_cast<int32_t>(buf.size()));
            if (n < 0) return "";
        }
        buf.resize(static_cast<size_t>(n));
        return buf;
    };

    const std::string before = prev_msgs.empty() ? "" : format_list(prev_msgs, false);
    prev_msgs.push_back({new_msg.role.c_str(), new_msg.content.c_str()});
    const std::string after = format_list(prev_msgs, add_ass);
    if (after.empty()) return "";
    if (!before.empty() && after.size() >= before.size() && after.compare(0, before.size(), before) == 0) {
        return after.substr(before.size());
    }
    return after;
}

void release_loaded_locked() {
    g_chat_msgs.clear();
    g_chat_template.clear();
    g_system_prompt_pos = 0;
    g_current_pos = 0;

    if (g_sampler) {
        llama_sampler_free(g_sampler);
        g_sampler = nullptr;
    }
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

llama_sampler * create_sampler(float temp, float top_p, int top_k, float repeat_penalty) {
    auto sparams = llama_sampler_chain_default_params();
    llama_sampler * chain = llama_sampler_chain_init(sparams);

    const float pen = std::max(1.0f, repeat_penalty);
    if (pen > 1.001f) {
        llama_sampler_chain_add(chain, llama_sampler_init_penalties(64, pen, 0.0f, 0.0f));
    }

    if (temp <= 0.01f) {
        llama_sampler_chain_add(chain, llama_sampler_init_greedy());
    } else {
        if (top_k > 0) {
            llama_sampler_chain_add(chain, llama_sampler_init_top_k(top_k));
        }
        llama_sampler_chain_add(chain, llama_sampler_init_top_p(std::clamp(top_p, 0.05f, 1.0f), 1));
        llama_sampler_chain_add(chain, llama_sampler_init_temp(temp));
        llama_sampler_chain_add(chain, llama_sampler_init_dist(LLAMA_DEFAULT_SEED));
    }
    return chain;
}

void reset_kv_and_state_locked(bool clear_kv) {
    g_chat_msgs.clear();
    g_system_prompt_pos = 0;
    g_current_pos = 0;
    if (clear_kv && g_context) {
        llama_memory_clear(llama_get_memory(g_context), false);
    }
    if (g_sampler) {
        llama_sampler_reset(g_sampler);
    }
}

void shift_context_locked() {
    if (!g_context) return;
    const llama_pos keep_start = g_system_prompt_pos;
    const llama_pos available = g_current_pos - keep_start;
    if (available <= 4) {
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
        const std::vector<llama_token> & tokens,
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
        batch_clear(g_batch);
        for (int j = 0; j < cur; ++j) {
            const bool want_logit = compute_last_logit && (i + j == n_tokens - 1);
            batch_add(g_batch, tokens[i + j], g_current_pos + j, want_logit);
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

std::string get_model_meta_value(const llama_model * model, const char * key) {
    char buf[256];
    const int32_t n = llama_model_meta_val_str(model, key, buf, sizeof(buf));
    if (n <= 0) return "";
    return std::string(buf, std::min<int32_t>(n, static_cast<int32_t>(sizeof(buf) - 1)));
}

int process_system_prompt_locked(const std::string & system_prompt, bool use_chat_template) {
    reset_kv_and_state_locked(true);
    if (system_prompt.empty() || !g_model) {
        return 0;
    }
    const bool apply_tpl = use_chat_template && !g_chat_template.empty();

    std::string formatted;
    if (apply_tpl) {
        ChatEntry entry{"system", system_prompt};
        formatted = apply_chat_template_single(g_chat_template, g_chat_msgs, entry, false);
        if (!formatted.empty()) {
            g_chat_msgs.push_back(entry);
        } else {
            formatted = system_prompt + "\n\n";
        }
    } else {
        formatted = system_prompt + "\n\n";
    }

    const llama_vocab * vocab = llama_model_get_vocab(g_model);
    auto tokens = tokenize_text(vocab, formatted, true, apply_tpl);
    const int max_sys = std::max(16, (g_ctx_size - OVERFLOW_HEADROOM) / 2);
    if (static_cast<int>(tokens.size()) > max_sys) {
        tokens.resize(static_cast<size_t>(max_sys));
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
        LOGi("BitNet/llama.cpp lightweight backend initialized.");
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
        return env->NewStringUTF("تعذّر تشغيل النموذج. تأكد من سلامة ملف GGUF وتوفر ذاكرة كافية ودعم صيغة التكميم.");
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
        return env->NewStringUTF("الذاكرة غير كافية لإنشاء سياق التشغيل. جرّب نموذجاً أصغر أو قلل طول السياق.");
    }

    const char * tpl = llama_model_chat_template(model, nullptr);
    g_chat_template = (tpl != nullptr) ? std::string(tpl) : "";
    g_model = model;
    g_context = ctx;
    g_ctx_size = final_ctx;
    g_batch_size = final_batch;
    g_n_threads = threads;
    g_batch = llama_batch_init(final_batch, 0, 1);
    g_batch_allocated = true;
    g_sampler = create_sampler(temp, top_p, top_k, repeat_penalty);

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
        llama_sampler_free(g_sampler);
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
       << "\"hasChatTemplate\":" << (!g_chat_template.empty() ? "true" : "false")
       << "}";
    return env->NewStringUTF(os.str().c_str());
}

JNIEXPORT jstring JNICALL
Java_com_bitnet_mobile_data_BitNetEngine_nativeSystemInfo(JNIEnv * env, jobject /*thiz*/) {
    std::lock_guard<std::mutex> lock(g_mutex);
    const char * sys = llama_print_system_info();
    return env->NewStringUTF(sys ? sys : "");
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
        return env->NewStringUTF("{\"error\":\"تعذّر تهيئة البث المباشر.\"}");
    }

    const char * up = env->GetStringUTFChars(juser_prompt, nullptr);
    std::string user_prompt(up ? up : "");
    if (up) env->ReleaseStringUTFChars(juser_prompt, up);

    const bool apply_tpl = (use_chat_template == JNI_TRUE) && !g_chat_template.empty();

    std::string formatted_user;
    if (apply_tpl) {
        ChatEntry entry{"user", user_prompt};
        formatted_user = apply_chat_template_single(g_chat_template, g_chat_msgs, entry, true);
        if (!formatted_user.empty()) {
            g_chat_msgs.push_back(entry);
        } else {
            formatted_user = "المستخدم: " + user_prompt + "\nالمساعد: ";
        }
    } else {
        formatted_user = "المستخدم: " + user_prompt + "\nالمساعد: ";
    }

    const llama_vocab * vocab = llama_model_get_vocab(g_model);
    const bool add_bos = (g_current_pos == 0);
    auto prompt_tokens = tokenize_text(vocab, formatted_user, add_bos, apply_tpl);
    const int max_prompt_tokens = std::max(16, g_ctx_size - OVERFLOW_HEADROOM - 16);
    if (static_cast<int>(prompt_tokens.size()) > max_prompt_tokens) {
        prompt_tokens.resize(static_cast<size_t>(max_prompt_tokens));
    }

    const int64_t t_prompt_start = ggml_time_us();
    if (!decode_tokens_in_batches_locked(prompt_tokens, true)) {
        if (g_stop_flag.load()) {
            return env->NewStringUTF("{\"promptTokens\":0,\"generatedTokens\":0,\"promptMs\":0,\"genMs\":0,\"stopped\":true,\"error\":\"\"}");
        }
        return env->NewStringUTF("{\"error\":\"تعذّر تحليل الرسالة داخل المحرك.\"}");
    }
    const int64_t t_prompt_end = ggml_time_us();

    const int max_new = std::clamp(static_cast<int>(n_predict), 1, 4096);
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

        const llama_token new_token = llama_sampler_sample(g_sampler, g_context, -1);
        llama_sampler_accept(g_sampler, new_token);

        if (llama_vocab_is_eog(vocab, new_token)) {
            break;
        }

        const std::string piece = token_to_piece(vocab, new_token);
        utf8_buffer += piece;
        full_assistant_text += piece;

        const size_t ready_len = valid_utf8_prefix_len(utf8_buffer);
        if (ready_len > 0) {
            emit_utf8_bytes(env, callback, on_token, utf8_buffer.substr(0, ready_len));
            utf8_buffer.erase(0, ready_len);
        }

        generated++;

        if (i + 1 < max_new) {
            batch_clear(g_batch);
            batch_add(g_batch, new_token, g_current_pos, true);
            if (llama_decode(g_context, g_batch) != 0) {
                LOGe("llama_decode failed during token generation at step %d", i);
                break;
            }
        }
        g_current_pos++;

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
        g_chat_msgs.push_back({"assistant", full_assistant_text});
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
        return env->NewStringUTF("{\"error\":\"شغّل نموذجاً أولاً قبل بدء الاختبار.\"}");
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
        return env->NewStringUTF("{\"error\":\"الذاكرة غير كافية لإجراء الاختبار.\"}");
    }
    llama_batch batch = llama_batch_init(static_cast<int>(cparams.n_batch), 0, 1);

    llama_memory_clear(llama_get_memory(bctx), false);
    const int64_t t_pp0 = ggml_time_us();
    int decoded = 0;
    while (decoded < pp) {
        const int cur = std::min(pp - decoded, static_cast<int>(cparams.n_batch));
        batch_clear(batch);
        for (int j = 0; j < cur; ++j) {
            batch_add(batch, 1, decoded + j, (decoded + j == pp - 1));
        }
        if (llama_decode(bctx, batch) != 0) {
            llama_batch_free(batch);
            llama_free(bctx);
            return env->NewStringUTF("{\"error\":\"تعذّر إكمال اختبار القراءة.\"}");
        }
        decoded += cur;
    }
    const int64_t t_pp1 = ggml_time_us();

    llama_memory_clear(llama_get_memory(bctx), false);
    const int64_t t_tg0 = ggml_time_us();
    for (int i = 0; i < tg; ++i) {
        if (g_stop_flag.load(std::memory_order_relaxed)) break;
        batch_clear(batch);
        batch_add(batch, 1, i, true);
        if (llama_decode(bctx, batch) != 0) {
            llama_batch_free(batch);
            llama_free(bctx);
            return env->NewStringUTF("{\"error\":\"تعذّر إكمال اختبار التوليد.\"}");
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
