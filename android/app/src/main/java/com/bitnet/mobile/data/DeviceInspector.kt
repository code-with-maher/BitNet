package com.bitnet.mobile.data

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.StatFs
import android.system.Os
import android.system.OsConstants
import java.io.File

object DeviceInspector {

    fun inspect(context: Context): DeviceReport {
        val supportedAbis = Build.SUPPORTED_ABIS.toList()
        val primaryAbi = supportedAbis.firstOrNull() ?: "غير معروف"
        val isArm64 = supportedAbis.contains("arm64-v8a")

        val cpuInfo = readCpuFeatures()
        val hasNeon = isArm64 || cpuInfo.contains("asimd") || cpuInfo.contains("neon")
        val hasDotProd = cpuInfo.contains("asimddp")
        val hasFp16 = cpuInfo.contains("asimdhp") || cpuInfo.contains("fphp")
        val hasI8mm = cpuInfo.contains("i8mm")
        val hasSve = cpuInfo.contains("sve")

        val cpuCores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
        val recommendedThreads = when {
            cpuCores >= 8 -> 4
            cpuCores >= 6 -> 4
            cpuCores >= 4 -> 3
            else -> cpuCores
        }

        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)
        val totalRamMb = memInfo.totalMem / (1024L * 1024L)
        val availableRamMb = memInfo.availMem / (1024L * 1024L)

        val statFs = StatFs(context.filesDir.absolutePath)
        val freeStorageMb = statFs.availableBytes / (1024L * 1024L)
        val totalStorageMb = statFs.totalBytes / (1024L * 1024L)

        val pageSizeBytes = runCatching { Os.sysconf(OsConstants._SC_PAGESIZE) }.getOrDefault(4096L)
        val pageSizeKb = (pageSizeBytes / 1024L).toInt().coerceAtLeast(4)

        val androidVersion = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"
        val deviceModel = "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}"

        val abiStatus = if (isArm64) CompatibilityLevel.READY else CompatibilityLevel.UNSUPPORTED
        val ramStatus = when {
            totalRamMb >= 5500L -> CompatibilityLevel.READY
            totalRamMb >= 3000L -> CompatibilityLevel.CAUTION
            else -> CompatibilityLevel.UNSUPPORTED
        }
        val storageStatus = when {
            freeStorageMb >= 4096L -> CompatibilityLevel.READY
            freeStorageMb >= 2048L -> CompatibilityLevel.CAUTION
            else -> CompatibilityLevel.UNSUPPORTED
        }
        val apiStatus = when {
            Build.VERSION.SDK_INT >= 31 -> CompatibilityLevel.READY
            Build.VERSION.SDK_INT >= 26 -> CompatibilityLevel.CAUTION
            else -> CompatibilityLevel.UNSUPPORTED
        }

        val featuresList = buildList {
            if (hasNeon) add("NEON")
            if (hasDotProd) add("DotProd")
            if (hasFp16) add("FP16")
            if (hasI8mm) add("I8MM")
            if (hasSve) add("SVE")
        }

        val checks = listOf(
            DeviceCheckItem(
                title = "معمارية المعالج (ABI)",
                value = primaryAbi,
                detail = if (isArm64) {
                    "متوافق مع محرك BitNet الأصلي المبني على arm64-v8a."
                } else {
                    "المحرك المضمّن يتطلب جهازاً بمعمارية arm64-v8a (64-بت)."
                },
                status = abiStatus
            ),
            DeviceCheckItem(
                title = "تعليمات ARM المتقدمة",
                value = if (featuresList.isEmpty()) "غير محددة" else featuresList.joinToString(" • "),
                detail = "NEON أساسي لتسريع نوى I2_S، بينما DotProd وFP16 وI8MM ترفع سرعة النماذج القياسية.",
                status = if (hasNeon) CompatibilityLevel.READY else CompatibilityLevel.CAUTION
            ),
            DeviceCheckItem(
                title = "الذاكرة العشوائية (RAM)",
                value = "${formatMbArabic(availableRamMb)} متاحة / ${formatMbArabic(totalRamMb)}",
                detail = when (ramStatus) {
                    CompatibilityLevel.READY -> "كافية لتشغيل BitNet-b1.58-2B-4T ونماذج GGUF حتى 3B–4B."
                    CompatibilityLevel.CAUTION -> "مناسبة للنماذج الصغيرة (0.5B–2B). قلّل حجم السياق إن لزم."
                    CompatibilityLevel.UNSUPPORTED -> "ذاكرة محدودة جداً؛ يُنصح بنماذج 270M–0.7B فقط."
                },
                status = ramStatus
            ),
            DeviceCheckItem(
                title = "مساحة التخزين الحرة",
                value = formatMbArabic(freeStorageMb),
                detail = "نموذج BitNet الأساسي يحتاج ~1.2 جيجابايت (موصى به 2–4 جيجابايت فارغة).",
                status = storageStatus
            ),
            DeviceCheckItem(
                title = "أنوية المعالج والخيوط",
                value = "$cpuCores أنوية (موصى: $recommendedThreads خيوط)",
                detail = "تشغيل 4 خيوط على المعالجات ثمانية النواة يوازن بين السرعة وتقليل السخونة.",
                status = if (cpuCores >= 4) CompatibilityLevel.READY else CompatibilityLevel.CAUTION
            ),
            DeviceCheckItem(
                title = "نظام التشغيل وحجم الصفحة",
                value = "$androidVersion • ${pageSizeKb} KB",
                detail = "التطبيق متوافق مع أندرويد 8.0+ ومترجم بمحاذاة صفحات 16 KB (NDK r28.2).",
                status = apiStatus
            )
        )

        return DeviceReport(
            primaryAbi = primaryAbi,
            supportedAbis = supportedAbis,
            isArm64 = isArm64,
            hasNeon = hasNeon,
            hasDotProd = hasDotProd,
            hasFp16 = hasFp16,
            hasI8mm = hasI8mm,
            hasSve = hasSve,
            cpuCores = cpuCores,
            recommendedThreads = recommendedThreads,
            totalRamMb = totalRamMb,
            availableRamMb = availableRamMb,
            isLowRamDevice = am.isLowRamDevice,
            freeStorageMb = freeStorageMb,
            totalStorageMb = totalStorageMb,
            androidVersion = androidVersion,
            sdkInt = Build.VERSION.SDK_INT,
            pageSizeKb = pageSizeKb,
            deviceModel = deviceModel,
            checks = checks
        )
    }

    private fun readCpuFeatures(): String {
        return runCatching {
            val file = File("/proc/cpuinfo")
            if (!file.canRead()) return ""
            file.readLines()
                .firstOrNull { it.startsWith("Features", ignoreCase = true) }
                ?.lowercase()
                ?: ""
        }.getOrDefault("")
    }
}
