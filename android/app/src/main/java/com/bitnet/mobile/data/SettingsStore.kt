package com.bitnet.mobile.data

import android.content.Context

/**
 * Lightweight local preference store keeping user settings across restarts.
 */
class SettingsStore(context: Context) {

    private val prefs = context.getSharedPreferences("bitnet_prefs", Context.MODE_PRIVATE)

    var autoTuneEnabled: Boolean
        get() = prefs.getBoolean(KEY_AUTO_TUNE, true)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_TUNE, value).apply()

    var darkTheme: Boolean
        get() = prefs.getBoolean(KEY_DARK_THEME, true)
        set(value) = prefs.edit().putBoolean(KEY_DARK_THEME, value).apply()

    var dynamicColor: Boolean
        get() = prefs.getBoolean(KEY_DYNAMIC_COLOR, false)
        set(value) = prefs.edit().putBoolean(KEY_DYNAMIC_COLOR, value).apply()

    var systemPrompt: String
        get() = prefs.getString(KEY_SYSTEM_PROMPT, null) ?: InferenceConfig().systemPrompt
        set(value) = prefs.edit().putString(KEY_SYSTEM_PROMPT, value).apply()

    var manualThreads: Int?
        get() = if (prefs.contains(KEY_THREADS)) prefs.getInt(KEY_THREADS, 4) else null
        set(value) {
            if (value == null) prefs.edit().remove(KEY_THREADS).apply()
            else prefs.edit().putInt(KEY_THREADS, value).apply()
        }

    var manualContextSize: Int
        get() = prefs.getInt(KEY_CTX, 2048)
        set(value) = prefs.edit().putInt(KEY_CTX, value).apply()

    var manualMaxTokens: Int
        get() = prefs.getInt(KEY_MAX_TOKENS, 256)
        set(value) = prefs.edit().putInt(KEY_MAX_TOKENS, value).apply()

    var manualTemperature: Float
        get() = prefs.getFloat(KEY_TEMP, 0.7f)
        set(value) = prefs.edit().putFloat(KEY_TEMP, value).apply()

    var manualUseMmap: Boolean
        get() = prefs.getBoolean(KEY_MMAP, true)
        set(value) = prefs.edit().putBoolean(KEY_MMAP, value).apply()

    var manualUseChatTemplate: Boolean
        get() = prefs.getBoolean(KEY_CHAT_TPL, true)
        set(value) = prefs.edit().putBoolean(KEY_CHAT_TPL, value).apply()

    fun saveManualConfig(config: InferenceConfig) {
        prefs.edit()
            .putInt(KEY_THREADS, config.threads)
            .putInt(KEY_CTX, config.contextSize)
            .putInt(KEY_MAX_TOKENS, config.maxTokens)
            .putFloat(KEY_TEMP, config.temperature)
            .putBoolean(KEY_MMAP, config.useMmap)
            .putBoolean(KEY_CHAT_TPL, config.useChatTemplate)
            .putString(KEY_SYSTEM_PROMPT, config.systemPrompt)
            .apply()
    }

    fun restoreManualConfig(fallback: InferenceConfig): InferenceConfig {
        return fallback.copy(
            threads = manualThreads ?: fallback.threads,
            contextSize = manualContextSize,
            maxTokens = manualMaxTokens,
            temperature = manualTemperature,
            useMmap = manualUseMmap,
            useChatTemplate = manualUseChatTemplate,
            systemPrompt = systemPrompt
        )
    }

    private companion object {
        const val KEY_AUTO_TUNE = "auto_tune"
        const val KEY_DARK_THEME = "dark_theme"
        const val KEY_DYNAMIC_COLOR = "dynamic_color"
        const val KEY_SYSTEM_PROMPT = "system_prompt"
        const val KEY_THREADS = "threads"
        const val KEY_CTX = "ctx_size"
        const val KEY_MAX_TOKENS = "max_tokens"
        const val KEY_TEMP = "temperature"
        const val KEY_MMAP = "use_mmap"
        const val KEY_CHAT_TPL = "use_chat_template"
    }
}
