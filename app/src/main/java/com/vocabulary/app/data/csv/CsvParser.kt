package com.vocabulary.app.data.csv

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/**
 * CSV 文本解码。
 * 词书来源常常是 Excel 导出，编码可能是 UTF-8（带或不带 BOM）或 GBK/GB18030，
 * 这里先按 BOM 判断，再严格试 UTF-8，失败则退回 GB18030。
 */
object CsvTextDecoder {

    private val UTF8_BOM = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())

    fun decode(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""

        if (bytes.startsWith(UTF8_BOM)) {
            return String(bytes, UTF8_BOM.size, bytes.size - UTF8_BOM.size, Charsets.UTF_8)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        }

        strictDecode(bytes, Charsets.UTF_8)?.let { return it }

        // GB18030 是 GBK 的超集，能覆盖国内 Excel 默认导出的编码
        strictDecode(bytes, Charset.forName("GB18030"))?.let { return it }

        return String(bytes, Charsets.UTF_8)
    }

    private fun strictDecode(bytes: ByteArray, charset: Charset): String? = try {
        charset.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes))
            .toString()
    } catch (_: CharacterCodingException) {
        null
    }

    private fun ByteArray.startsWith(prefix: ByteArray): Boolean {
        if (size < prefix.size) return false
        return prefix.indices.all { this[it] == prefix[it] }
    }
}

/** 最小但正确的 CSV 解析：支持引号包裹、"" 转义、字段内换行、CRLF/LF/CR 三种换行、逗号/分号/制表符分隔 */
object CsvParser {

    fun detectDelimiter(text: String): Char {
        val firstLine = text.lineSequence().firstOrNull { it.isNotBlank() } ?: return ','
        var inQuotes = false
        var commas = 0
        var semicolons = 0
        var tabs = 0
        for (ch in firstLine) {
            when {
                ch == '"' -> inQuotes = !inQuotes
                inQuotes -> Unit
                ch == ',' -> commas++
                ch == ';' -> semicolons++
                ch == '\t' -> tabs++
            }
        }
        return when {
            tabs > commas && tabs > semicolons -> '\t'
            semicolons > commas -> ';'
            else -> ','
        }
    }

    fun parse(text: String, delimiter: Char = detectDelimiter(text)): List<List<String>> {
        val source = text.removePrefix("\uFEFF")
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val cell = StringBuilder()
        var inQuotes = false
        var i = 0

        fun endRow() {
            row.add(cell.toString())
            cell.clear()
            rows.add(row)
            row = mutableListOf()
        }

        while (i < source.length) {
            val ch = source[i]
            when {
                inQuotes -> {
                    if (ch == '"') {
                        if (i + 1 < source.length && source[i + 1] == '"') {
                            cell.append('"')
                            i++
                        } else {
                            inQuotes = false
                        }
                    } else {
                        cell.append(ch)
                    }
                }

                ch == '"' -> inQuotes = true
                ch == delimiter -> {
                    row.add(cell.toString())
                    cell.clear()
                }

                ch == '\n' -> endRow()
                ch == '\r' -> {
                    // CRLF 时等到 \n 再结束行，单独的 CR 也能识别
                    if (i + 1 >= source.length || source[i + 1] != '\n') endRow()
                }

                else -> cell.append(ch)
            }
            i++
        }

        if (cell.isNotEmpty() || row.isNotEmpty()) endRow()

        return rows.filter { columns -> columns.any { it.isNotBlank() } }
    }
}
