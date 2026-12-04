//! 在解压和解析时分别限制输入大小；词包逐条入库，本地 TSV 使用严格 UTF-8 解码。
package dev.qingstudy.ime

import android.util.JsonReader
import android.util.JsonToken
import java.io.FilterInputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.security.DigestInputStream
import java.security.MessageDigest
import java.text.Normalizer
import java.util.zip.GZIPInputStream

internal object ReferenceInput {
    const val TSV_LIMIT = 8L * 1024 * 1024
    private const val UNPACKED_LIMIT = 128L * 1024 * 1024

    fun localName(name: String): String {
        val normalized = Normalizer.normalize(name, Normalizer.Form.NFC)
        require(normalized.length in 5..255 && normalized.endsWith(".tsv", ignoreCase = true) &&
            normalized.none { it == '/' || it == '\\' || it.isISOControl() || it in '\u202a'..'\u202e' || it in '\u2066'..'\u2069' }) {
            "请选择带有有效文件名的 .tsv 文件"
        }
        return normalized
    }

    fun readTsv(input: InputStream, writer: ReferenceDatabase.Writer, metadata: ReferenceInstalled): ReferenceInstalled {
        val source = Limited(input, TSV_LIMIT, "词表超过 8 MiB")
        val hash = MessageDigest.getInstance("SHA-256")
        InputStreamReader(DigestInputStream(source, hash), Charsets.UTF_8.newDecoder()).buffered().use { reader ->
            var number = 0
            while (true) {
                val line = reader.readLine() ?: break
                number++
                val row = if (number == 1) line.removePrefix("\uFEFF") else line
                if (row.isBlank()) continue
                val tab = row.indexOf('\t')
                require(tab >= 0 && row.indexOf('\t', tab + 1) < 0) { "第 ${number} 行应为「词头 ↹ 释义」两列" }
                val word = row.substring(0, tab).trim()
                val sense = row.substring(tab + 1).trim()
                require(word.isNotEmpty() && sense.isNotEmpty() && '\u0000' !in row) { "第 ${number} 行词头或释义无效" }
                require(word.length <= 2048 && sense.length <= 65536) { "第 ${number} 行过长，请分行整理词条" }
                writer.add(listOf(word), "", listOf(sense))
            }
        }
        require(writer.count > 0) { "文件没有词条" }
        return metadata.copy(entries = writer.count, bytes = source.count, sha256 = hex(hash.digest()))
    }

    fun readPacked(input: InputStream, writer: ReferenceDatabase.Writer, expected: Int) {
        val plain = Limited(GZIPInputStream(input, 32768), UNPACKED_LIMIT, "词典解压后过大")
        JsonReader(InputStreamReader(plain, Charsets.UTF_8.newDecoder()).buffered()).use { reader ->
            reader.beginArray()
            while (reader.hasNext()) {
                require(writer.count < expected) { "词条数量超过目录声明" }
                reader.beginArray()
                val words = readStrings(reader, maxCount = 256, maxLength = 2048)
                val label = readString(reader, 8192)
                val senses = readStrings(reader, maxCount = 1024, maxLength = 65536)
                require(senses.sumOf { it.length } <= 131072) { "词条释义过长" }
                reader.endArray()
                writer.add(words, label, senses)
            }
            reader.endArray()
            require(reader.peek() == JsonToken.END_DOCUMENT) { "词包结尾有多余数据" }
        }
    }

    private fun readStrings(reader: JsonReader, maxCount: Int, maxLength: Int): List<String> {
        reader.beginArray()
        val values = buildList {
            while (reader.hasNext()) {
                require(size < maxCount) { "单条词条内容过多" }
                val value = readString(reader, maxLength)
                require(value.isNotBlank()) { "词头或释义为空" }
                add(value)
            }
        }
        reader.endArray()
        require(values.isNotEmpty()) { "词头或释义为空" }
        return values
    }

    private fun readString(reader: JsonReader, maxLength: Int): String {
        require(reader.peek() == JsonToken.STRING) { "词包内容格式有误" }
        return reader.nextString().also { require(it.length <= maxLength && '\u0000' !in it) { "词包字段过长或含有空字符" } }
    }

    fun hex(bytes: ByteArray): String {
        val digits = "0123456789abcdef"
        return buildString(bytes.size * 2) {
            for (byte in bytes) {
                append(digits[(byte.toInt() and 255) shr 4])
                append(digits[byte.toInt() and 15])
            }
        }
    }

    class Limited(input: InputStream, private val limit: Long, private val message: String) : FilterInputStream(input) {
        var count = 0L
            private set

        override fun read(): Int = super.read().also { if (it >= 0) charge(1) }

        override fun read(bytes: ByteArray, offset: Int, length: Int): Int =
            super.read(bytes, offset, length).also { if (it > 0) charge(it) }

        private fun charge(length: Int) {
            count += length
            require(count <= limit) { message }
        }
    }
}
