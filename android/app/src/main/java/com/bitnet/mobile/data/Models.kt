package com.bitnet.mobile.data

enum class CompatibilityLevel {
    READY,
    CAUTION,
    UNSUPPORTED
}

enum class DeviceTier(val labelAr: String) {
    COMPACT("اقتصادي"),
    BALANCED("متوسط"),
    FLAGSHIP("قوي")
}

data class GgufHeaderInfo(
    val isValid: Boolean,
    val errorMessage: String = "",
    val version: Int = 0,
    val tensorCount: Long = 0L,
    val kvCount: Long = 0L,
    val architecture: String = "",
    val modelName: String = "",
    val fileTypeCode: Int = -1,
    val fileTypeLabel: String = "غير معروف",
    val contextLength: Int = 0,
    val embeddingLength: Int = 0,
    val blockCount: Int = 0,
    val hasChatTemplate: Boolean = false,
    val isBitNetI2s: Boolean = false,
    val isTlKernelRequired: Boolean = false
)

data class StoredModel(
    val path: String,
    val fileName: String,
    val sizeBytes: Long,
    val header: GgufHeaderInfo?,
    val addedAtMs: Long = System.currentTimeMillis()
) {
    val displayName: String
        get() = header?.modelName?.takeIf { it.isNotBlank() } ?: fileName.removeSuffix(".gguf")

    fun estimatedRamMb(ctxSize: Int): Long {
        val fileMb = sizeBytes / (1024L * 1024L)
        val kvMb = estimateKvCacheMb(
            ctxSize = ctxSize,
            blockCount = header?.blockCount ?: 24,
            embeddingLength = header?.embeddingLength ?: 2048
        )
        return fileMb + kvMb + 350L
    }
}

fun estimateKvCacheMb(ctxSize: Int, blockCount: Int, embeddingLength: Int): Long {
    val layers = blockCount.coerceAtLeast(8).toLong()
    val embd = embeddingLength.coerceAtLeast(512).toLong()
    val bytes = 2L * layers * embd * ctxSize.toLong()
    return (bytes / (1024L * 1024L)).coerceAtLeast(32L)
}

data class InferenceConfig(
    val contextSize: Int = 2048,
    val threads: Int = 4,
    val batchSize: Int = 256,
    val maxTokens: Int = 256,
    val temperature: Float = 0.7f,
    val topP: Float = 0.9f,
    val topK: Int = 40,
    val repeatPenalty: Float = 1.1f,
    val useMmap: Boolean = true,
    val useChatTemplate: Boolean = true,
    val systemPrompt: String = "أنت مساعد ذكي يعمل محلياً على الجهاز دون إنترنت. أجب بدقة ووضوح وبإيجاز مفيد."
)

data class LoadedModelInfo(
    val desc: String,
    val name: String,
    val arch: String,
    val sizeBytes: Long,
    val params: Long,
    val nCtxTrain: Int,
    val nCtx: Int,
    val nBatch: Int,
    val nThreads: Int,
    val nEmbd: Int,
    val nLayer: Int,
    val nVocab: Int,
    val hasChatTemplate: Boolean
)

data class GenerationStats(
    val promptTokens: Int = 0,
    val generatedTokens: Int = 0,
    val promptMs: Double = 0.0,
    val genMs: Double = 0.0,
    val ctxUsed: Int = 0,
    val ctxMax: Int = 0,
    val stopped: Boolean = false
) {
    val genTokensPerSec: Double
        get() = if (genMs > 1.0 && generatedTokens > 0) generatedTokens / (genMs / 1000.0) else 0.0
}

data class BenchmarkResult(
    val modelDesc: String,
    val sizeGiB: Double,
    val paramsB: Double,
    val ppTokens: Int,
    val tgTokens: Int,
    val threads: Int,
    val ppTps: Double,
    val tgTps: Double,
    val ppMs: Double,
    val tgMs: Double
)

enum class MessageRole { USER, ASSISTANT, SYSTEM_NOTE }

data class ChatMessage(
    val id: Long,
    val role: MessageRole,
    val text: String,
    val isStreaming: Boolean = false,
    val stats: GenerationStats? = null
)

data class DeviceReport(
    val primaryAbi: String,
    val isArm64: Boolean,
    val hasNeon: Boolean,
    val hasDotProd: Boolean,
    val hasFp16: Boolean,
    val hasI8mm: Boolean,
    val cpuCores: Int,
    val recommendedThreads: Int,
    val totalRamMb: Long,
    val availableRamMb: Long,
    val isLowRamDevice: Boolean,
    val freeStorageMb: Long,
    val deviceModel: String
)

data class SmartProfile(
    val tier: DeviceTier,
    val config: InferenceConfig,
    val summaryAr: String,
    val reasonAr: String,
    val recommendedModelId: String
)

data class DownloadableModel(
    val id: String,
    val title: String,
    val subtitle: String,
    val fileName: String,
    val downloadUrl: String,
    val sizeBytes: Long,
    val minRamMb: Long,
    val recommendedRamMb: Long,
    val quantBadge: String,
    val supportsArabicWell: Boolean,
    val isOfficialBitNet: Boolean = false
)

enum class DownloadPhase {
    DOWNLOADING,
    VERIFYING,
    PAUSED
}

data class DownloadState(
    val modelId: String,
    val fileName: String,
    val phase: DownloadPhase,
    val downloadedBytes: Long,
    val totalBytes: Long,
    val speedBytesPerSec: Long = 0L
) {
    val fraction: Float
        get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

data class PendingImport(
    val uriString: String,
    val displayName: String,
    val sizeBytes: Long,
    val header: GgufHeaderInfo
)

fun formatBytesArabic(bytes: Long): String {
    if (bytes <= 0L) return "0 بايت"
    val kb = 1024.0
    val mb = kb * 1024.0
    val gb = mb * 1024.0
    return when {
        bytes >= gb -> String.format(java.util.Locale.US, "%.2f جيجابايت", bytes / gb)
        bytes >= mb -> String.format(java.util.Locale.US, "%.0f ميجابايت", bytes / mb)
        bytes >= kb -> String.format(java.util.Locale.US, "%.0f كيلوبايت", bytes / kb)
        else -> "$bytes بايت"
    }
}

fun formatMbArabic(mb: Long): String {
    return if (mb >= 1024L) {
        String.format(java.util.Locale.US, "%.1f جيجابايت", mb / 1024.0)
    } else {
        "$mb ميجابايت"
    }
}

fun formatSpeedArabic(bytesPerSec: Long): String {
    if (bytesPerSec <= 0L) return ""
    val mbPerSec = bytesPerSec / (1024.0 * 1024.0)
    return if (mbPerSec >= 1.0) {
        String.format(java.util.Locale.US, "%.1f م.ب/ث", mbPerSec)
    } else {
        String.format(java.util.Locale.US, "%.0f ك.ب/ث", bytesPerSec / 1024.0)
    }
}
