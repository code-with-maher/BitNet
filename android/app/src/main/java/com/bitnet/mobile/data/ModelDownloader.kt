package com.bitnet.mobile.data

import android.os.StatFs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import kotlin.coroutines.coroutineContext

/**
 * Resumable HTTPS GGUF downloader using only the Android platform HTTP client.
 * Supports Hugging Face CDN redirects, HTTP Range resume, disk space checks, and GGUF validation.
 */
class ModelDownloader(private val modelsDir: File) {

    fun partialBytesFor(fileName: String): Long {
        val part = File(modelsDir, "$fileName.part")
        return if (part.exists() && part.isFile) part.length() else 0L
    }

    fun deletePartial(fileName: String) {
        val part = File(modelsDir, "$fileName.part")
        if (part.exists()) part.delete()
    }

    suspend fun download(
        model: DownloadableModel,
        onProgress: (DownloadState) -> Unit
    ): Result<StoredModel> = withContext(Dispatchers.IO) {
        val target = File(modelsDir, model.fileName)
        val part = File(modelsDir, "${model.fileName}.part")

        var connection: HttpURLConnection? = null
        try {
            modelsDir.mkdirs()
            val existingBytes = if (part.exists()) part.length() else 0L
            val neededBytes = (model.sizeBytes - existingBytes).coerceAtLeast(0L)
            val freeBytes = StatFs(modelsDir.absolutePath).availableBytes
            if (model.sizeBytes > 0L && freeBytes < neededBytes + 64L * 1024L * 1024L) {
                return@withContext Result.failure<StoredModel>(
                    IllegalStateException(
                        "المساحة غير كافية. المطلوب ${formatBytesArabic(neededBytes)} والمتاح ${formatBytesArabic(freeBytes)}."
                    )
                )
            }

            var currentUrl = model.downloadUrl
            var resumeFrom = existingBytes
            var redirects = 0
            var result: Result<StoredModel>? = null

            while (result == null) {
                coroutineContext.ensureActive()
                val url = URL(currentUrl)
                if (!url.protocol.equals("https", ignoreCase = true)) {
                    throw IllegalStateException("يُسمح فقط بالتنزيل عبر اتصال آمن (HTTPS).")
                }
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    connectTimeout = 20_000
                    readTimeout = 30_000
                    setRequestProperty("User-Agent", "BitNetMobile/2.0 (Android)")
                    if (resumeFrom > 0L) {
                        setRequestProperty("Range", "bytes=$resumeFrom-")
                    }
                }
                connection = conn
                conn.connect()

                val code = conn.responseCode
                if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                    val location = conn.getHeaderField("Location")
                        ?: throw IllegalStateException("تعذّر متابعة رابط التنزيل.")
                    val resolved = URL(url, location).toString()
                    conn.disconnect()
                    connection = null
                    currentUrl = resolved
                    redirects++
                    if (redirects > 8) throw IllegalStateException("تجاوز عدد إعادة التوجيه الحد المسموح.")
                    continue
                }

                if (code == 416 && resumeFrom > 0L) {
                    conn.disconnect()
                    connection = null
                    part.delete()
                    resumeFrom = 0L
                    continue
                }

                if (code != HttpURLConnection.HTTP_OK && code != HttpURLConnection.HTTP_PARTIAL) {
                    throw IllegalStateException("تعذّر بدء التنزيل (رمز الاستجابة $code).")
                }

                val isResumed = (code == HttpURLConnection.HTTP_PARTIAL && resumeFrom > 0L)
                if (!isResumed && resumeFrom > 0L) {
                    part.delete()
                    resumeFrom = 0L
                }

                val contentLen = conn.contentLengthLong
                val totalBytes = when {
                    contentLen > 0L -> resumeFrom + contentLen
                    model.sizeBytes > 0L -> model.sizeBytes
                    else -> -1L
                }

                var downloaded = resumeFrom
                var speedWindowBytes = 0L
                var speedWindowStart = System.currentTimeMillis()
                var currentSpeed = 0L
                var lastEmit = 0L

                onProgress(
                    DownloadState(
                        modelId = model.id,
                        fileName = model.fileName,
                        phase = DownloadPhase.DOWNLOADING,
                        downloadedBytes = downloaded,
                        totalBytes = totalBytes,
                        speedBytesPerSec = 0L
                    )
                )

                val buffer = ByteArray(128 * 1024)
                BufferedInputStream(conn.inputStream, 256 * 1024).use { input ->
                    FileOutputStream(part, isResumed).use { output ->
                        while (true) {
                            coroutineContext.ensureActive()
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            speedWindowBytes += read

                            val now = System.currentTimeMillis()
                            val elapsed = now - speedWindowStart
                            if (elapsed >= 600L) {
                                currentSpeed = (speedWindowBytes * 1000L) / elapsed
                                speedWindowBytes = 0L
                                speedWindowStart = now
                            }
                            if (now - lastEmit >= 120L) {
                                lastEmit = now
                                onProgress(
                                    DownloadState(
                                        modelId = model.id,
                                        fileName = model.fileName,
                                        phase = DownloadPhase.DOWNLOADING,
                                        downloadedBytes = downloaded,
                                        totalBytes = totalBytes,
                                        speedBytesPerSec = currentSpeed
                                    )
                                )
                            }
                        }
                        output.flush()
                    }
                }

                conn.disconnect()
                connection = null

                onProgress(
                    DownloadState(
                        modelId = model.id,
                        fileName = model.fileName,
                        phase = DownloadPhase.VERIFYING,
                        downloadedBytes = downloaded,
                        totalBytes = totalBytes.coerceAtLeast(downloaded),
                        speedBytesPerSec = 0L
                    )
                )

                if (target.exists()) target.delete()
                if (!part.renameTo(target)) {
                    part.copyTo(target, overwrite = true)
                    part.delete()
                }

                val header = GgufInspector.inspectFile(target)
                result = if (!header.isValid) {
                    target.delete()
                    Result.failure(
                        IllegalStateException(header.errorMessage.ifBlank { "الملف المحمّل غير صالح." })
                    )
                } else {
                    Result.success(
                        StoredModel(
                            path = target.absolutePath,
                            fileName = target.name,
                            sizeBytes = target.length(),
                            header = header,
                            addedAtMs = target.lastModified()
                        )
                    )
                }
            }

            result
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Result.failure<StoredModel>(
                IllegalStateException(
                    when (t) {
                        is UnknownHostException -> "لا يوجد اتصال بالإنترنت."
                        is SocketTimeoutException -> "انتهت مهلة الاتصال. اضغط استئناف لإكمال التنزيل."
                        else -> t.localizedMessage ?: "تعذّر تنزيل النموذج."
                    }
                )
            )
        } finally {
            runCatching { connection?.disconnect() }
        }
    }
}
