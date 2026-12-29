package com.bitnet.mobile.data

/**
 * Curated catalog of verified, public, direct-download GGUF v3 models hosted on Hugging Face.
 * All URLs and sizes were checked via HTTP HEAD + Range requests (no login/token required).
 */
object ModelCatalog {

    val downloadableModels: List<DownloadableModel> = listOf(
        DownloadableModel(
            id = "bitnet-2b-4t-i2s",
            title = "BitNet b1.58 2B (الرسمي)",
            subtitle = "نموذج ثلاثي 1.58-بت سريع وموفّر للطاقة • يركّز على الإنجليزية",
            fileName = "BitNet-b1.58-2B-4T-i2_s.gguf",
            downloadUrl = "https://huggingface.co/microsoft/BitNet-b1.58-2B-4T-gguf/resolve/main/ggml-model-i2_s.gguf",
            sizeBytes = 1_187_801_280L,
            minRamMb = 3000L,
            recommendedRamMb = 4096L,
            quantBadge = "I2_S",
            supportsArabicWell = false,
            isOfficialBitNet = true
        ),
        DownloadableModel(
            id = "qwen3-0.6b-q4km",
            title = "Qwen3 0.6B",
            subtitle = "خفيف وسريع جداً • مناسب للهواتف الاقتصادية ويدعم العربية",
            fileName = "Qwen3-0.6B-Q4_K_M.gguf",
            downloadUrl = "https://huggingface.co/unsloth/Qwen3-0.6B-GGUF/resolve/main/Qwen3-0.6B-Q4_K_M.gguf",
            sizeBytes = 396_705_472L,
            minRamMb = 1800L,
            recommendedRamMb = 2800L,
            quantBadge = "Q4_K_M",
            supportsArabicWell = true
        ),
        DownloadableModel(
            id = "qwen25-0.5b-q4km",
            title = "Qwen2.5 0.5B Instruct",
            subtitle = "فائق الخفة وسريع الاستجابة • يدعم المحادثة العربية البسيطة",
            fileName = "qwen2.5-0.5b-instruct-q4_k_m.gguf",
            downloadUrl = "https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/main/qwen2.5-0.5b-instruct-q4_k_m.gguf",
            sizeBytes = 491_400_032L,
            minRamMb = 1800L,
            recommendedRamMb = 2800L,
            quantBadge = "Q4_K_M",
            supportsArabicWell = true
        ),
        DownloadableModel(
            id = "qwen3-1.7b-q4km",
            title = "Qwen3 1.7B",
            subtitle = "أفضل توازن للجودة والسرعة • دعم ممتاز للعربية",
            fileName = "Qwen3-1.7B-Q4_K_M.gguf",
            downloadUrl = "https://huggingface.co/unsloth/Qwen3-1.7B-GGUF/resolve/main/Qwen3-1.7B-Q4_K_M.gguf",
            sizeBytes = 1_107_409_472L,
            minRamMb = 3200L,
            recommendedRamMb = 4500L,
            quantBadge = "Q4_K_M",
            supportsArabicWell = true
        ),
        DownloadableModel(
            id = "qwen25-1.5b-q4km",
            title = "Qwen2.5 1.5B Instruct",
            subtitle = "محادثة متزنة وواضحة بالعربية والإنجليزية",
            fileName = "qwen2.5-1.5b-instruct-q4_k_m.gguf",
            downloadUrl = "https://huggingface.co/Qwen/Qwen2.5-1.5B-Instruct-GGUF/resolve/main/qwen2.5-1.5b-instruct-q4_k_m.gguf",
            sizeBytes = 1_117_320_736L,
            minRamMb = 3200L,
            recommendedRamMb = 4500L,
            quantBadge = "Q4_K_M",
            supportsArabicWell = true
        ),
        DownloadableModel(
            id = "gemma3-1b-q4km",
            title = "Gemma 3 1B Instruct",
            subtitle = "نموذج مدمج متعدد اللغات من Google",
            fileName = "gemma-3-1b-it-Q4_K_M.gguf",
            downloadUrl = "https://huggingface.co/unsloth/gemma-3-1b-it-GGUF/resolve/main/gemma-3-1b-it-Q4_K_M.gguf",
            sizeBytes = 806_058_272L,
            minRamMb = 2500L,
            recommendedRamMb = 3800L,
            quantBadge = "Q4_K_M",
            supportsArabicWell = true
        ),
        DownloadableModel(
            id = "llama32-1b-q4km",
            title = "Llama 3.2 1B Instruct",
            subtitle = "سريع ومناسب للتعليمات القصيرة والتلخيص",
            fileName = "Llama-3.2-1B-Instruct-Q4_K_M.gguf",
            downloadUrl = "https://huggingface.co/bartowski/Llama-3.2-1B-Instruct-GGUF/resolve/main/Llama-3.2-1B-Instruct-Q4_K_M.gguf",
            sizeBytes = 807_694_464L,
            minRamMb = 2500L,
            recommendedRamMb = 3800L,
            quantBadge = "Q4_K_M",
            supportsArabicWell = false
        ),
        DownloadableModel(
            id = "falcon3-1b-q4km",
            title = "Falcon 3 1B Instruct",
            subtitle = "خفيف ومصمم للأجهزة الطرفية",
            fileName = "Falcon3-1B-Instruct-Q4_K_M.gguf",
            downloadUrl = "https://huggingface.co/bartowski/Falcon3-1B-Instruct-GGUF/resolve/main/Falcon3-1B-Instruct-Q4_K_M.gguf",
            sizeBytes = 1_057_044_640L,
            minRamMb = 3000L,
            recommendedRamMb = 4200L,
            quantBadge = "Q4_K_M",
            supportsArabicWell = false
        ),
        DownloadableModel(
            id = "llama32-3b-q4km",
            title = "Llama 3.2 3B Instruct",
            subtitle = "قدرات أعلى للتحليل والكتابة • للأجهزة المتوسطة/القوية",
            fileName = "Llama-3.2-3B-Instruct-Q4_K_M.gguf",
            downloadUrl = "https://huggingface.co/bartowski/Llama-3.2-3B-Instruct-GGUF/resolve/main/Llama-3.2-3B-Instruct-Q4_K_M.gguf",
            sizeBytes = 2_019_377_696L,
            minRamMb = 5000L,
            recommendedRamMb = 6500L,
            quantBadge = "Q4_K_M",
            supportsArabicWell = false
        ),
        DownloadableModel(
            id = "qwen25-3b-q4km",
            title = "Qwen2.5 3B Instruct",
            subtitle = "جودة عالية في اللغة العربية والمهام المعقدة",
            fileName = "qwen2.5-3b-instruct-q4_k_m.gguf",
            downloadUrl = "https://huggingface.co/Qwen/Qwen2.5-3B-Instruct-GGUF/resolve/main/qwen2.5-3b-instruct-q4_k_m.gguf",
            sizeBytes = 2_104_932_768L,
            minRamMb = 5200L,
            recommendedRamMb = 7000L,
            quantBadge = "Q4_K_M",
            supportsArabicWell = true
        ),
        DownloadableModel(
            id = "qwen3-4b-q4km",
            title = "Qwen3 4B",
            subtitle = "أداء متقدم بالعربية والإنجليزية • للهواتف القوية فقط",
            fileName = "Qwen3-4B-Q4_K_M.gguf",
            downloadUrl = "https://huggingface.co/unsloth/Qwen3-4B-GGUF/resolve/main/Qwen3-4B-Q4_K_M.gguf",
            sizeBytes = 2_497_281_312L,
            minRamMb = 6000L,
            recommendedRamMb = 8000L,
            quantBadge = "Q4_K_M",
            supportsArabicWell = true
        ),
        DownloadableModel(
            id = "gemma3-4b-q4km",
            title = "Gemma 3 4B Instruct",
            subtitle = "إجابات دقيقة ومتعددة اللغات • للهواتف القوية فقط",
            fileName = "gemma-3-4b-it-Q4_K_M.gguf",
            downloadUrl = "https://huggingface.co/unsloth/gemma-3-4b-it-GGUF/resolve/main/gemma-3-4b-it-Q4_K_M.gguf",
            sizeBytes = 2_489_894_016L,
            minRamMb = 6000L,
            recommendedRamMb = 8000L,
            quantBadge = "Q4_K_M",
            supportsArabicWell = true
        )
    )
}
