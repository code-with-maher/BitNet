package com.bitnet.mobile.data

import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.concurrent.Executors

/**
 * Kotlin bridge to the native BitNet.cpp / llama.cpp engine (`libbitnet_jni.so`).
 * All heavy inference and loading calls execute sequentially on a single dedicated worker thread
 * so UI frames stay responsive and native state remains strictly serialized.
 */
class BitNetEngine {

    interface TokenCallback {
        fun onToken(utf8Bytes: ByteArray)
    }

    private val engineDispatcher = Executors.newSingleThreadExecutor { r ->
        Thread(r, "BitNetEngineThread").apply { isDaemon = true }
    }.asCoroutineDispatcher()

    @Volatile
    private var nativeLoaded = false

    private fun ensureLibraryLoaded() {
        if (!nativeLoaded) {
            synchronized(this) {
                if (!nativeLoaded) {
                    System.loadLibrary("bitnet_jni")
                    nativeInit()
                    nativeLoaded = true
                }
            }
        }
    }

    suspend fun systemInfo(): String = withContext(engineDispatcher) {
        runCatching {
            ensureLibraryLoaded()
            nativeSystemInfo()
        }.getOrElse {
            "تعذّر تحميل المكتبة الأصلية libbitnet_jni.so: ${it.localizedMessage}"
        }
    }

    suspend fun loadModel(
        path: String,
        config: InferenceConfig
    ): Result<LoadedModelInfo> = withContext(engineDispatcher) {
        runCatching {
            ensureLibraryLoaded()
            val error = nativeLoadModel(
                path = path,
                nCtx = config.contextSize,
                nThreads = config.threads,
                nBatch = config.batchSize,
                useMmap = config.useMmap,
                temp = config.temperature,
                topP = config.topP,
                topK = config.topK,
                repeatPenalty = config.repeatPenalty
            )
            if (error.isNotEmpty()) {
                throw IllegalStateException(error)
            }
            nativeResetChat(config.systemPrompt, config.useChatTemplate)
            parseLoadedModelInfo(nativeGetLoadedModelInfo())
        }
    }

    suspend fun updateSampler(config: InferenceConfig) = withContext(engineDispatcher) {
        if (!nativeLoaded) return@withContext
        nativeUpdateSampler(
            temp = config.temperature,
            topP = config.topP,
            topK = config.topK,
            repeatPenalty = config.repeatPenalty
        )
    }

    suspend fun resetChat(config: InferenceConfig): Int = withContext(engineDispatcher) {
        if (!nativeLoaded) return@withContext -1
        nativeResetChat(config.systemPrompt, config.useChatTemplate)
    }

    suspend fun generateResponse(
        userPrompt: String,
        config: InferenceConfig,
        onChunk: (String) -> Unit
    ): Result<GenerationStats> = withContext(engineDispatcher) {
        runCatching {
            ensureLibraryLoaded()
            val rawJson = nativeGenerateResponse(
                userPrompt = userPrompt,
                nPredict = config.maxTokens,
                useChatTemplate = config.useChatTemplate,
                callback = object : TokenCallback {
                    override fun onToken(utf8Bytes: ByteArray) {
                        if (utf8Bytes.isNotEmpty()) {
                            onChunk(String(utf8Bytes, Charsets.UTF_8))
                        }
                    }
                }
            )
            val json = JSONObject(rawJson)
            val err = json.optString("error", "")
            if (err.isNotEmpty()) {
                throw IllegalStateException(err)
            }
            GenerationStats(
                promptTokens = json.optInt("promptTokens", 0),
                generatedTokens = json.optInt("generatedTokens", 0),
                promptMs = json.optDouble("promptMs", 0.0),
                genMs = json.optDouble("genMs", 0.0),
                ctxUsed = json.optInt("ctxUsed", 0),
                ctxMax = json.optInt("ctxMax", 0),
                stopped = json.optBoolean("stopped", false)
            )
        }
    }

    fun requestStop() {
        if (nativeLoaded) {
            nativeRequestStop()
        }
    }

    suspend fun benchmark(
        nPrompt: Int,
        nGen: Int,
        nThreads: Int
    ): Result<BenchmarkResult> = withContext(engineDispatcher) {
        runCatching {
            ensureLibraryLoaded()
            val raw = nativeBenchmark(nPrompt, nGen, nThreads)
            val json = JSONObject(raw)
            val err = json.optString("error", "")
            if (err.isNotEmpty()) {
                throw IllegalStateException(err)
            }
            BenchmarkResult(
                modelDesc = json.optString("modelDesc", ""),
                sizeGiB = json.optDouble("sizeGiB", 0.0),
                paramsB = json.optDouble("paramsB", 0.0),
                ppTokens = json.optInt("ppTokens", nPrompt),
                tgTokens = json.optInt("tgTokens", nGen),
                threads = json.optInt("threads", nThreads),
                ppTps = json.optDouble("ppTps", 0.0),
                tgTps = json.optDouble("tgTps", 0.0),
                ppMs = json.optDouble("ppMs", 0.0),
                tgMs = json.optDouble("tgMs", 0.0)
            )
        }
    }

    suspend fun unload() = withContext(engineDispatcher) {
        if (nativeLoaded) {
            nativeUnload()
        }
    }

    fun close() {
        if (nativeLoaded) {
            runCatching { nativeShutdown() }
        }
        engineDispatcher.close()
    }

    private fun parseLoadedModelInfo(raw: String): LoadedModelInfo {
        val json = JSONObject(raw)
        return LoadedModelInfo(
            desc = json.optString("desc", ""),
            name = json.optString("name", ""),
            arch = json.optString("arch", ""),
            sizeBytes = json.optLong("sizeBytes", 0L),
            params = json.optLong("params", 0L),
            nCtxTrain = json.optInt("nCtxTrain", 0),
            nCtx = json.optInt("nCtx", 0),
            nBatch = json.optInt("nBatch", 0),
            nThreads = json.optInt("nThreads", 0),
            nEmbd = json.optInt("nEmbd", 0),
            nLayer = json.optInt("nLayer", 0),
            nVocab = json.optInt("nVocab", 0),
            hasChatTemplate = json.optBoolean("hasChatTemplate", false)
        )
    }

    private external fun nativeInit(): Int
    private external fun nativeLoadModel(
        path: String,
        nCtx: Int,
        nThreads: Int,
        nBatch: Int,
        useMmap: Boolean,
        temp: Float,
        topP: Float,
        topK: Int,
        repeatPenalty: Float
    ): String

    private external fun nativeUpdateSampler(
        temp: Float,
        topP: Float,
        topK: Int,
        repeatPenalty: Float
    )

    private external fun nativeGetLoadedModelInfo(): String
    private external fun nativeSystemInfo(): String
    private external fun nativeResetChat(systemPrompt: String, useChatTemplate: Boolean): Int
    private external fun nativeGenerateResponse(
        userPrompt: String,
        nPredict: Int,
        useChatTemplate: Boolean,
        callback: TokenCallback
    ): String

    private external fun nativeRequestStop()
    private external fun nativeBenchmark(nPrompt: Int, nGen: Int, nThreads: Int): String
    private external fun nativeUnload()
    private external fun nativeShutdown()
}
