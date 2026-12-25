package com.bitnet.mobile.data

import android.content.Context
import android.net.Uri
import android.os.StatFs
import android.provider.OpenableColumns
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.coroutines.coroutineContext

class ModelRepository(private val context: Context) {

    val modelsDir: File = File(context.filesDir, "models").apply { mkdirs() }

    suspend fun listStoredModels(): List<StoredModel> = withContext(Dispatchers.IO) {
        val dirs = buildList {
            add(modelsDir)
            context.getExternalFilesDir("models")?.let { if (it.exists()) add(it) }
        }
        dirs.flatMap { dir ->
            dir.listFiles().orEmpty()
                .filter { it.isFile && it.name.endsWith(".gguf", ignoreCase = true) }
        }.distinctBy { it.absolutePath }
            .sortedByDescending { it.lastModified() }
            .map { file ->
                StoredModel(
                    path = file.absolutePath,
                    fileName = file.name,
                    sizeBytes = file.length(),
                    header = GgufInspector.inspectFile(file),
                    addedAtMs = file.lastModified()
                )
            }
    }

    suspend fun inspectUriForImport(uri: Uri): Result<PendingImport> = withContext(Dispatchers.IO) {
        runCatching {
            val (name, size) = queryDisplayNameAndSize(uri)
            val header = GgufInspector.inspectUri(context, uri)
            PendingImport(
                uriString = uri.toString(),
                displayName = name,
                sizeBytes = size,
                header = header
            )
        }
    }

    suspend fun importUriToAppStorage(
        pending: PendingImport,
        onProgress: (Float, Long, Long) -> Unit
    ): Result<StoredModel> = withContext(Dispatchers.IO) {
        val safeName = sanitizeFileName(pending.displayName)
        val target = File(modelsDir, safeName)
        val temp = File(modelsDir, "$safeName.part")

        try {
            val available = StatFs(modelsDir.absolutePath).availableBytes
            if (pending.sizeBytes > 0L && available < pending.sizeBytes + 64L * 1024L * 1024L) {
                return@withContext Result.failure(
                    IllegalStateException(
                        "مساحة التخزين الحرة غير كافية. المطلوب ${formatBytesArabic(pending.sizeBytes)} والمتاح ${formatBytesArabic(available)}."
                    )
                )
            }

            val uri = Uri.parse(pending.uriString)
            val input = context.contentResolver.openInputStream(uri)
                ?: return@withContext Result.failure(IllegalStateException("تعذّر فتح الملف المحدد للاستيراد."))

            var copied = 0L
            val total = pending.sizeBytes
            val buffer = ByteArray(1024 * 1024)

            input.use { src ->
                FileOutputStream(temp).use { dst ->
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = src.read(buffer)
                        if (read < 0) break
                        dst.write(buffer, 0, read)
                        copied += read
                        val frac = if (total > 0L) (copied.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
                        onProgress(frac, copied, total)
                    }
                    dst.flush()
                }
            }

            if (target.exists()) target.delete()
            if (!temp.renameTo(target)) {
                temp.copyTo(target, overwrite = true)
                temp.delete()
            }

            val header = GgufInspector.inspectFile(target)
            if (!header.isValid) {
                target.delete()
                return@withContext Result.failure(
                    IllegalStateException(header.errorMessage.ifBlank { "الملف المستورد ليس GGUF صالحاً." })
                )
            }

            Result.success(
                StoredModel(
                    path = target.absolutePath,
                    fileName = target.name,
                    sizeBytes = target.length(),
                    header = header,
                    addedAtMs = target.lastModified()
                )
            )
        } catch (ce: CancellationException) {
            temp.delete()
            throw ce
        } catch (t: Throwable) {
            temp.delete()
            Result.failure(t)
        }
    }

    suspend fun inspectDirectPath(rawPath: String): Result<StoredModel> = withContext(Dispatchers.IO) {
        val trimmed = rawPath.trim()
        if (trimmed.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("يرجى إدخال مسار ملف GGUF أولاً."))
        }
        val file = File(trimmed)
        if (!file.exists() || !file.isFile) {
            return@withContext Result.failure(IllegalArgumentException("الملف غير موجود في المسار: $trimmed"))
        }
        if (!file.canRead()) {
            return@withContext Result.failure(IllegalArgumentException("لا توجد صلاحية لقراءة هذا المسار. استخدم زر «اختيار ملف GGUF» لاستيراده بأمان."))
        }
        val header = GgufInspector.inspectFile(file)
        if (!header.isValid) {
            return@withContext Result.failure(IllegalArgumentException(header.errorMessage))
        }
        Result.success(
            StoredModel(
                path = file.absolutePath,
                fileName = file.name,
                sizeBytes = file.length(),
                header = header,
                addedAtMs = file.lastModified()
            )
        )
    }

    suspend fun deleteModel(path: String): Boolean = withContext(Dispatchers.IO) {
        val file = File(path)
        if (file.canonicalPath.startsWith(modelsDir.canonicalPath) && file.exists()) {
            file.delete()
        } else {
            false
        }
    }

    private fun queryDisplayNameAndSize(uri: Uri): Pair<String, Long> {
        var name = "model.gguf"
        var size = -1L
        context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
            null,
            null,
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameIdx >= 0 && !cursor.isNull(nameIdx)) name = cursor.getString(nameIdx)
                if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) size = cursor.getLong(sizeIdx)
            }
        }
        return name to size
    }

    private fun sanitizeFileName(raw: String): String {
        val cleaned = raw.replace(Regex("""[^a-zA-Z0-9._\-\u0600-\u06FF]"""), "_").trim('_')
        val base = cleaned.ifBlank { "bitnet_model" }
        return if (base.endsWith(".gguf", ignoreCase = true)) base else "$base.gguf"
    }
}
