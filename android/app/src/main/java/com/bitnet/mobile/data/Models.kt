package com.bitnet.mobile.data

enum class CompatibilityLevel {
    READY,
    CAUTION,
    UNSUPPORTED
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
        // Model weights + KV cache + runtime compute buffers overhead (~350 MB)
        return fileMb + kvMb + 350L
    }
}

fun estimateKvCacheMb(ctxSize: Int, blockCount: Int, embeddingLength: Int): Long {
    val layers = blockCount.coerceAtLeast(8).toLong()
    val embd = embeddingLength.coerceAtLeast(512).toLong()
    // Conservative FP16 K+V estimate (assuming typical GQA or MHA scaled safely)
    val bytes = 2L * layers * embd * ctxSize.toLong() * 2L / 2L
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
    val systemPrompt: String = "أنت مساعد ذكي يعمل محلياً بالكامل على جهاز أندرويد دون إنترنت. أجب بدقة ووضوح وبإيجاز مفيد."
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

    val promptTokensPerSec: Double
        get() = if (promptMs > 1.0 && promptTokens > 0) promptTokens / (promptMs / 1000.0) else 0.0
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

data class DeviceCheckItem(
    val title: String,
    val value: String,
    val detail: String,
    val status: CompatibilityLevel
)

data class DeviceReport(
    val primaryAbi: String,
    val supportedAbis: List<String>,
    val isArm64: Boolean,
    val hasNeon: Boolean,
    val hasDotProd: Boolean,
    val hasFp16: Boolean,
    val hasI8mm: Boolean,
    val hasSve: Boolean,
    val cpuCores: Int,
    val recommendedThreads: Int,
    val totalRamMb: Long,
    val availableRamMb: Long,
    val isLowRamDevice: Boolean,
    val freeStorageMb: Long,
    val totalStorageMb: Long,
    val androidVersion: String,
    val sdkInt: Int,
    val pageSizeKb: Int,
    val deviceModel: String,
    val checks: List<DeviceCheckItem>
)

data class ModelRequirementEntry(
    val title: String,
    val category: String,
    val params: String,
    val diskSize: String,
    val minRamGb: Float,
    val recommendedRamGb: Float,
    val armKernel: String,
    val x86Kernel: String,
    val languagesNote: String,
    val notes: String,
    val isBasicBitNet: Boolean = false,
    val isSupportedOnArm: Boolean = true
)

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
        bytes >= mb -> String.format(java.util.Locale.US, "%.1f ميجابايت", bytes / mb)
        bytes >= kb -> String.format(java.util.Locale.US, "%.0f كيلوبايت", bytes / kb)
        else -> "$bytes بايت"
    }
}

fun formatMbArabic(mb: Long): String {
    return if (mb >= 1024L) {
        String.format(java.util.Locale.US, "%.2f جيجابايت", mb / 1024.0)
    } else {
        "$mb ميجابايت"
    }
}
