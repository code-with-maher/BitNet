package com.bitnet.mobile.data

/**
 * Automatically selects safe, fast inference settings tailored to the user's device
 * and adapts context/batch budgets to each loaded model to minimize OOM risk and throttling.
 */
object SmartConfigTuner {

    fun buildProfile(
        report: DeviceReport,
        basePrompt: String
    ): SmartProfile {
        val totalRam = report.totalRamMb
        val isFlagship = !report.isLowRamDevice && totalRam >= 7500L && report.cpuCores >= 6
        val isBalanced = !report.isLowRamDevice && totalRam >= 4800L

        return when {
            isFlagship -> {
                val threads = if (report.hasI8mm || report.hasDotProd) {
                    report.recommendedThreads.coerceIn(4, 6)
                } else {
                    report.recommendedThreads.coerceIn(3, 4)
                }
                val config = InferenceConfig(
                    contextSize = 4096,
                    threads = threads,
                    batchSize = 256,
                    maxTokens = 384,
                    temperature = 0.7f,
                    topP = 0.9f,
                    topK = 40,
                    repeatPenalty = 1.1f,
                    useMmap = true,
                    useChatTemplate = true,
                    systemPrompt = basePrompt
                )
                SmartProfile(
                    tier = DeviceTier.FLAGSHIP,
                    config = config,
                    summaryAr = "جهاز قوي • سياق 4096 • $threads خيوط",
                    reasonAr = "تم ضبط السياق والخيوط لأفضل توازن بين السرعة وجودة الإجابات على ذاكرة ${formatMbArabic(totalRam)}.",
                    recommendedModelId = "qwen3-1.7b-q4km"
                )
            }

            isBalanced -> {
                val threads = report.recommendedThreads.coerceIn(3, 4)
                val config = InferenceConfig(
                    contextSize = 2048,
                    threads = threads,
                    batchSize = 256,
                    maxTokens = 256,
                    temperature = 0.7f,
                    topP = 0.9f,
                    topK = 40,
                    repeatPenalty = 1.1f,
                    useMmap = true,
                    useChatTemplate = true,
                    systemPrompt = basePrompt
                )
                SmartProfile(
                    tier = DeviceTier.BALANCED,
                    config = config,
                    summaryAr = "جهاز متوسط • سياق 2048 • $threads خيوط",
                    reasonAr = "إعداد متوازن يقلل استهلاك البطارية ويمنع إغلاق التطبيق على ذاكرة ${formatMbArabic(totalRam)}.",
                    recommendedModelId = "qwen3-1.7b-q4km"
                )
            }

            else -> {
                val threads = report.recommendedThreads.coerceIn(2, 3)
                val config = InferenceConfig(
                    contextSize = 1024,
                    threads = threads,
                    batchSize = 128,
                    maxTokens = 160,
                    temperature = 0.6f,
                    topP = 0.85f,
                    topK = 32,
                    repeatPenalty = 1.1f,
                    useMmap = true,
                    useChatTemplate = true,
                    systemPrompt = basePrompt
                )
                SmartProfile(
                    tier = DeviceTier.COMPACT,
                    config = config,
                    summaryAr = "جهاز اقتصادي • سياق 1024 • $threads خيوط",
                    reasonAr = "تم اختيار إعداد خفيف يراعي محدودية الذاكرة (${formatMbArabic(totalRam)}) لتشغيل مستقر.",
                    recommendedModelId = "qwen3-0.6b-q4km"
                )
            }
        }
    }

    /**
     * Adjusts context and batch size specifically for the selected model size and device available RAM.
     */
    fun tuneForModel(
        report: DeviceReport?,
        currentConfig: InferenceConfig,
        model: StoredModel
    ): InferenceConfig {
        if (report == null) return currentConfig
        val header = model.header
        val trainedCtx = header?.contextLength?.takeIf { it > 0 } ?: currentConfig.contextSize

        val budgetRamMb = (report.availableRamMb * 0.82f).toLong()
            .coerceAtLeast((report.totalRamMb * 0.55f).toLong())
        val modelMb = model.sizeBytes / (1024L * 1024L)
        val headroomMb = budgetRamMb - modelMb - 350L

        val safeCtx = when {
            headroomMb < 250L -> 512
            headroomMb < 600L -> 1024
            headroomMb < 1400L -> 2048
            else -> currentConfig.contextSize
        }.coerceAtMost(currentConfig.contextSize)
            .coerceAtMost(trainedCtx)
            .coerceAtLeast(512)

        val safeBatch = when {
            safeCtx <= 512 -> 64
            safeCtx <= 1024 -> 128
            else -> currentConfig.batchSize.coerceAtMost(256)
        }

        val useChatTpl = header?.hasChatTemplate ?: currentConfig.useChatTemplate

        return currentConfig.copy(
            contextSize = safeCtx,
            batchSize = safeBatch,
            useChatTemplate = useChatTpl,
            useMmap = true
        )
    }

    fun evaluateCompatibility(
        model: DownloadableModel,
        report: DeviceReport?
    ): CompatibilityLevel {
        if (report == null) return CompatibilityLevel.CAUTION
        if (!report.isArm64) return CompatibilityLevel.UNSUPPORTED
        return when {
            report.totalRamMb >= model.recommendedRamMb -> CompatibilityLevel.READY
            report.totalRamMb >= model.minRamMb -> CompatibilityLevel.CAUTION
            else -> CompatibilityLevel.UNSUPPORTED
        }
    }

    fun compatibilityLabel(level: CompatibilityLevel): String = when (level) {
        CompatibilityLevel.READY -> "مناسب لجهازك"
        CompatibilityLevel.CAUTION -> "قد يكون ثقيلاً"
        CompatibilityLevel.UNSUPPORTED -> "يحتاج ذاكرة أكبر"
    }
}
