package com.bitnet.mobile.data

import android.content.Context
import android.net.Uri
import java.io.BufferedInputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Lightweight streaming GGUF v2/v3 header reader.
 * Reads only metadata key/value entries without allocating tensor weights or huge vocab arrays,
 * so multi-gigabyte models can be verified and inspected in milliseconds before copying.
 */
object GgufInspector {

    private const val GGUF_MAGIC = 0x46554747 // "GGUF" little-endian
    private const val MAX_STRING_LEN = 64 * 1024
    private const val MAX_KV_TO_SCAN = 256

    // GGUF metadata value types
    private const val TYPE_UINT8 = 0
    private const val TYPE_INT8 = 1
    private const val TYPE_UINT16 = 2
    private const val TYPE_INT16 = 3
    private const val TYPE_UINT32 = 4
    private const val TYPE_INT32 = 5
    private const val TYPE_FLOAT32 = 6
    private const val TYPE_BOOL = 7
    private const val TYPE_STRING = 8
    private const val TYPE_ARRAY = 9
    private const val TYPE_UINT64 = 10
    private const val TYPE_INT64 = 11
    private const val TYPE_FLOAT64 = 12

    fun inspectFile(file: File): GgufHeaderInfo {
        if (!file.exists() || !file.canRead()) {
            return GgufHeaderInfo(false, "تعذّرت قراءة الملف المحدد.")
        }
        return runCatching {
            FileInputStream(file).use { inspectStream(it) }
        }.getOrElse {
            GgufHeaderInfo(false, "تعذّر تحليل ترويسة GGUF: ${it.localizedMessage ?: "خطأ غير معروف"}")
        }
    }

    fun inspectUri(context: Context, uri: Uri): GgufHeaderInfo {
        return runCatching {
            context.contentResolver.openInputStream(uri)?.use { inspectStream(it) }
                ?: GgufHeaderInfo(false, "تعذّر فتح الملف عبر مزوّد التخزين.")
        }.getOrElse {
            GgufHeaderInfo(false, "تعذّر تحليل ترويسة GGUF: ${it.localizedMessage ?: "خطأ غير معروف"}")
        }
    }

    private fun inspectStream(rawStream: InputStream): GgufHeaderInfo {
        val stream = BufferedInputStream(rawStream, 32 * 1024)
        val reader = LittleEndianReader(stream)

        val magic = reader.readInt()
        if (magic != GGUF_MAGIC) {
            return GgufHeaderInfo(false, "الملف ليس بصيغة GGUF صالحة (ترويسة Magic غير مطابقة).")
        }

        val version = reader.readInt()
        if (version !in 2..3) {
            return GgufHeaderInfo(
                isValid = false,
                errorMessage = "إصدار GGUF ($version) غير مدعوم. الإصدارات المدعومة هي v2 وv3.",
                version = version
            )
        }

        val tensorCount = reader.readLong()
        val kvCount = reader.readLong()

        var arch = ""
        var name = ""
        var fileType = -1
        var ctxLength = 0
        var embdLength = 0
        var blockCount = 0
        var hasChatTemplate = false

        val scanCount = kvCount.coerceAtMost(MAX_KV_TO_SCAN.toLong()).toInt()
        for (i in 0 until scanCount) {
            val key = reader.readString(keep = true) ?: break
            val type = reader.readInt()

            when (key) {
                "general.architecture" -> if (type == TYPE_STRING) arch = reader.readString(true).orEmpty() else skipValue(reader, type)
                "general.name" -> if (type == TYPE_STRING) name = reader.readString(true).orEmpty() else skipValue(reader, type)
                "general.file_type" -> fileType = readIntLike(reader, type) ?: -1
                "tokenizer.chat_template" -> {
                    if (type == TYPE_STRING) {
                        val tpl = reader.readString(keep = false)
                        hasChatTemplate = (tpl != null)
                    } else {
                        skipValue(reader, type)
                    }
                }
                else -> {
                    when {
                        key.endsWith(".context_length") -> ctxLength = readIntLike(reader, type) ?: ctxLength
                        key.endsWith(".embedding_length") -> embdLength = readIntLike(reader, type) ?: embdLength
                        key.endsWith(".block_count") -> blockCount = readIntLike(reader, type) ?: blockCount
                        else -> {
                            if (!skipValue(reader, type)) break
                        }
                    }
                }
            }
        }

        val label = mapFileTypeLabel(fileType)
        val isI2s = fileType == 41
        val isTl = fileType == 42 || fileType == 43

        return GgufHeaderInfo(
            isValid = true,
            version = version,
            tensorCount = tensorCount,
            kvCount = kvCount,
            architecture = arch,
            modelName = name,
            fileTypeCode = fileType,
            fileTypeLabel = label,
            contextLength = ctxLength,
            embeddingLength = embdLength,
            blockCount = blockCount,
            hasChatTemplate = hasChatTemplate,
            isBitNetI2s = isI2s,
            isTlKernelRequired = isTl
        )
    }

    private fun readIntLike(reader: LittleEndianReader, type: Int): Int? {
        return when (type) {
            TYPE_UINT32, TYPE_INT32 -> reader.readInt()
            TYPE_UINT64, TYPE_INT64 -> reader.readLong().toInt()
            TYPE_UINT16, TYPE_INT16 -> reader.readShort().toInt()
            TYPE_UINT8, TYPE_INT8 -> reader.readByte().toInt()
            else -> {
                skipValue(reader, type)
                null
            }
        }
    }

    private fun skipValue(reader: LittleEndianReader, type: Int): Boolean {
        return when (type) {
            TYPE_UINT8, TYPE_INT8, TYPE_BOOL -> reader.skipFully(1)
            TYPE_UINT16, TYPE_INT16 -> reader.skipFully(2)
            TYPE_UINT32, TYPE_INT32, TYPE_FLOAT32 -> reader.skipFully(4)
            TYPE_UINT64, TYPE_INT64, TYPE_FLOAT64 -> reader.skipFully(8)
            TYPE_STRING -> {
                val len = reader.readLong()
                if (len < 0) return false
                reader.skipFully(len)
            }
            TYPE_ARRAY -> {
                val elemType = reader.readInt()
                val count = reader.readLong()
                if (count < 0 || count > 50_000_000L) return false
                val fixedSize = when (elemType) {
                    TYPE_UINT8, TYPE_INT8, TYPE_BOOL -> 1L
                    TYPE_UINT16, TYPE_INT16 -> 2L
                    TYPE_UINT32, TYPE_INT32, TYPE_FLOAT32 -> 4L
                    TYPE_UINT64, TYPE_INT64, TYPE_FLOAT64 -> 8L
                    else -> -1L
                }
                if (fixedSize > 0L) {
                    reader.skipFully(fixedSize * count)
                } else {
                    for (j in 0 until count) {
                        if (!skipValue(reader, elemType)) return false
                    }
                    true
                }
            }
            else -> false
        }
    }

    fun mapFileTypeLabel(code: Int): String = when (code) {
        0 -> "F32 (دقة كاملة)"
        1 -> "F16 (نصف دقة)"
        2 -> "Q4_0"
        3 -> "Q4_1"
        7 -> "Q8_0 (8-بت)"
        8 -> "Q5_0"
        9 -> "Q5_1"
        10 -> "Q2_K"
        11 -> "Q3_K_S"
        12 -> "Q3_K_M"
        13 -> "Q3_K_L"
        14 -> "Q4_K_S"
        15 -> "Q4_K_M (موصى به)"
        16 -> "Q5_K_S"
        17 -> "Q5_K_M"
        18 -> "Q6_K"
        19 -> "IQ2_XXS"
        20 -> "IQ2_XS"
        21 -> "Q2_K_S"
        22 -> "IQ3_XS"
        23 -> "IQ3_XXS"
        24 -> "IQ1_S"
        25 -> "IQ4_NL"
        26 -> "IQ3_S"
        27 -> "IQ3_M"
        28 -> "IQ2_S"
        29 -> "IQ2_M"
        30 -> "IQ4_XS"
        31 -> "IQ1_M"
        32 -> "BF16"
        36 -> "TQ1_0 (ثلاثي)"
        37 -> "TQ2_0 (ثلاثي)"
        40 -> "Q1_0"
        41 -> "I2_S (BitNet 1.58-بت)"
        42 -> "TL1 (يتطلب نواة مخصصة)"
        43 -> "TL2 (لـ x86 فقط)"
        else -> if (code >= 0) "نوع #$code" else "غير محدد"
    }

    private class LittleEndianReader(private val input: InputStream) {
        private val buf8 = ByteArray(8)
        private val bb = ByteBuffer.wrap(buf8).order(ByteOrder.LITTLE_ENDIAN)

        private fun readExact(n: Int) {
            var offset = 0
            while (offset < n) {
                val read = input.read(buf8, offset, n - offset)
                if (read < 0) throw EOFException("نهاية مبكرة أثناء قراءة ترويسة GGUF")
                offset += read
            }
        }

        fun readByte(): Byte {
            val b = input.read()
            if (b < 0) throw EOFException()
            return b.toByte()
        }

        fun readShort(): Short {
            readExact(2)
            return bb.getShort(0)
        }

        fun readInt(): Int {
            readExact(4)
            return bb.getInt(0)
        }

        fun readLong(): Long {
            readExact(8)
            return bb.getLong(0)
        }

        fun readString(keep: Boolean): String? {
            val len = readLong()
            if (len < 0) return null
            if (!keep || len > MAX_STRING_LEN) {
                skipFully(len)
                return if (keep) null else ""
            }
            val bytes = ByteArray(len.toInt())
            var offset = 0
            while (offset < bytes.size) {
                val read = input.read(bytes, offset, bytes.size - offset)
                if (read < 0) throw EOFException()
                offset += read
            }
            return String(bytes, Charsets.UTF_8)
        }

        fun skipFully(total: Long): Boolean {
            var remaining = total
            val scratch = ByteArray(4096)
            while (remaining > 0) {
                val skipped = input.skip(remaining)
                if (skipped > 0) {
                    remaining -= skipped
                } else {
                    val toRead = minOf(remaining, scratch.size.toLong()).toInt()
                    val read = input.read(scratch, 0, toRead)
                    if (read < 0) return false
                    remaining -= read
                }
            }
            return true
        }
    }
}
