package com.bitnet.mobile.data

object ModelCatalog {

    val entries: List<ModelRequirementEntry> = listOf(
        ModelRequirementEntry(
            title = "BitNet-b1.58-2B-4T (النموذج الرسمي الأساسي)",
            category = "BitNet الرسمي",
            params = "2.4B (ثلاثي 1.58-بت)",
            diskSize = "~1.1 – 1.2 جيجابايت (I2_S)",
            minRamGb = 3.0f,
            recommendedRamGb = 4.0f,
            armKernel = "I2_S مدعوم مباشرة • TL1 يتطلب بناءً مخصصاً",
            x86Kernel = "I2_S / TL2",
            languagesNote = "يركّز أساساً على الإنجليزية.",
            notes = "النموذج الأساسي المرجعي في مستودع BitNet. أسرع حتى 5x وأقل استهلاكاً للطاقة مقارنة بنماذج F16 على ARM64.",
            isBasicBitNet = true
        ),
        ModelRequirementEntry(
            title = "bitnet_b1_58-large",
            category = "نماذج BitNet المجتمعية",
            params = "0.7B",
            diskSize = "~0.35 – 0.5 جيجابايت (I2_S)",
            minRamGb = 1.5f,
            recommendedRamGb = 2.5f,
            armKernel = "I2_S مدعوم مباشرة",
            x86Kernel = "I2_S / TL2",
            languagesNote = "إنجليزية بشكل رئيسي.",
            notes = "خيار خفيف جداً وممتاز لاختبار المحرك على الهواتف ذات الذاكرة المحدودة (2–3 GB RAM)."
        ),
        ModelRequirementEntry(
            title = "bitnet_b1_58-3B",
            category = "نماذج BitNet المجتمعية",
            params = "3.3B",
            diskSize = "~1.6 – 1.9 جيجابايت",
            minRamGb = 4.0f,
            recommendedRamGb = 6.0f,
            armKernel = "TL1 فقط في الجدول الرسمي",
            x86Kernel = "TL2",
            languagesNote = "إنجليزية بشكل رئيسي.",
            notes = "تحذير: في README الرسمي يتطلب نواة TL1 مسبقة الضبط الخاصة به بدلاً من I2_S القياسية.",
            isSupportedOnArm = false
        ),
        ModelRequirementEntry(
            title = "Falcon3-1B / 3B / 7B / 10B (1.58-bit)",
            category = "نماذج BitNet المجتمعية",
            params = "1B – 10B",
            diskSize = "0.6 – 5.2 جيجابايت (I2_S)",
            minRamGb = 2.5f,
            recommendedRamGb = 4.0f,
            armKernel = "I2_S مدعوم مباشرة",
            x86Kernel = "I2_S / TL2",
            languagesNote = "متعددة اللغات نسبياً حسب الإصدار.",
            notes = "نسخ 1B و3B مناسبة لمعظم الهواتف، بينما 7B/10B تحتاج هواتف بذاكرة 8–12 GB RAM."
        ),
        ModelRequirementEntry(
            title = "Falcon-E (1B / 3B Instruct)",
            category = "نماذج BitNet المجتمعية",
            params = "1B – 3B",
            diskSize = "0.6 – 1.8 جيجابايت (I2_S)",
            minRamGb = 2.5f,
            recommendedRamGb = 4.0f,
            armKernel = "I2_S مدعوم مباشرة",
            x86Kernel = "I2_S / TL2",
            languagesNote = "يدعم المحادثة عبر Chat Template.",
            notes = "نماذج مخصصة للأجهزة الطرفية مع دعم أفضل للتعليمات."
        ),
        ModelRequirementEntry(
            title = "Llama3-8B-1.58-100B-tokens",
            category = "نماذج BitNet المجتمعية",
            params = "8.0B",
            diskSize = "~3.2 – 4.0 جيجابايت (I2_S)",
            minRamGb = 6.0f,
            recommendedRamGb = 8.0f,
            armKernel = "I2_S مدعوم مباشرة",
            x86Kernel = "I2_S / TL2",
            languagesNote = "إنجليزية بشكل رئيسي.",
            notes = "يتطلب هاتفاً رائداً بذاكرة RAM لا تقل عن 8 GB مع تقليل حجم السياق إلى 1024–2048."
        ),
        ModelRequirementEntry(
            title = "BitNet-embedding-270M / 0.6B",
            category = "نماذج التضمين (Embeddings)",
            params = "270M / 0.6B",
            diskSize = "~0.2 – 0.6 جيجابايت",
            minRamGb = 1.5f,
            recommendedRamGb = 2.0f,
            armKernel = "غير مدعوم بنواة I2_S المسرّعة على ARM حالياً",
            x86Kernel = "I2_S مدعوم على x86",
            languagesNote = "متعددة اللغات (مخصصة للاسترجاع والتمثيل الدلالي وليست للدردشة).",
            notes = "وفق README الرسمي: نوى I2_S المسرّعة لهذه النماذج موجهة حالياً لمعالجات x86، وليست لنماذج المحادثة التفاعلية.",
            isSupportedOnArm = false
        ),
        ModelRequirementEntry(
            title = "نماذج GGUF قياسية عربية/متعددة اللغات (Qwen / Gemma / Llama 3.2)",
            category = "نماذج GGUF الأخرى",
            params = "0.5B – 4B (Q4_K_M / Q8_0)",
            diskSize = "0.4 – 2.8 جيجابايت",
            minRamGb = 2.0f,
            recommendedRamGb = 4.0f,
            armKernel = "مدعوم بالكامل عبر محرك llama.cpp المدمج",
            x86Kernel = "مدعوم بالكامل",
            languagesNote = "ممتازة للغة العربية (مثل Qwen2.5/Qwen3 وGemma3).",
            notes = "يمكنك إعطاء التطبيق أي ملف GGUF قياسي بتكميم Q4_0 أو Q4_K_M أو Q5_K_M أو Q6_K أو Q8_0 أو F16."
        )
    )

    val supportedFormats = listOf(
        "I2_S (BitNet 1.58-بت ثلاثي — الموصى به لـ BitNet على ARM64)",
        "Q4_K_M و Q4_K_S (أفضل توازن بين الحجم والجودة للنماذج العامة)",
        "Q4_0 و Q4_1 (سريعة وخفيفة على معالجات ARM)",
        "Q5_K_M و Q6_K (جودة أعلى بذاكرة إضافية)",
        "Q8_0 (جودة قريبة من الأصل، حجم أكبر)",
        "F16 / BF16 / F32 (للنماذج الصغيرة جداً فقط بسبب حجم الذاكرة)"
    )

    val unsupportedNotes = listOf(
        "صيغة TL2: مخصصة لمعالجات x86 (AVX2) فقط ولا تعمل على هواتف ARM64.",
        "صيغة TL1: تتطلب إعادة تجميع نواة مخصصة (codegen_tl1.py) مطابقة لأبعاد نموذج واحد محدد.",
        "تحذير من توثيق BitNet: استخدام تكميم I-quant مثل IQ2_XXS / IQ3_XXS مع نوى BitNet قد يعطي نتائج غير صحيحة.",
        "الملفات المشفّرة أو التالفة أو بصيغة safetensors مباشرة لا تُحمّل؛ يجب تحويلها إلى GGUF أولاً."
    )

    val conversionCommands = listOf(
        "# 1. تحميل نموذج BitNet الأساسي بصيغة GGUF مباشرة:\nhuggingface-cli download microsoft/BitNet-b1.58-2B-4T-gguf --local-dir models/BitNet-b1.58-2B-4T",
        "# 2. تحويل نموذج safetensors إلى GGUF (I2_S):\npython utils/convert-helper-bitnet.py ./models/bitnet-b1.58-2B-4T-bf16",
        "# 3. أو استخدام setup_env.py لإنتاج ggml-model-i2_s.gguf:\npython setup_env.py -md models/BitNet-b1.58-2B-4T -q i2_s"
    )
}
