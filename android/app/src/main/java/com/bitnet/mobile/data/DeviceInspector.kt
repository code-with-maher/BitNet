package com.bitnet.mobile.data

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.StatFs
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

        val deviceModel = "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}"

        return DeviceReport(
            primaryAbi = primaryAbi,
            isArm64 = isArm64,
            hasNeon = hasNeon,
            hasDotProd = hasDotProd,
            hasFp16 = hasFp16,
            hasI8mm = hasI8mm,
            cpuCores = cpuCores,
            recommendedThreads = recommendedThreads,
            totalRamMb = totalRamMb,
            availableRamMb = availableRamMb,
            isLowRamDevice = am.isLowRamDevice,
            freeStorageMb = freeStorageMb,
            deviceModel = deviceModel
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
