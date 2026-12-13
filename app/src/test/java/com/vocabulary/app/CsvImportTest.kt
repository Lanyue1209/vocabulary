package com.vocabulary.app

import com.vocabulary.app.data.csv.CsvParser
import com.vocabulary.app.data.csv.CsvTextDecoder
import com.vocabulary.app.data.csv.WordbookCsv
import com.vocabulary.app.data.study.FallbackScheduler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.nio.charset.Charset

class CsvImportTest {

    @Test
    fun `识别中文表头并抽取词条`() {
        val text = """
            单词,音标,释义,例句
            abandon,/əˈbændən/,放弃,"他放弃了这个计划"
            brilliant,/ˈbrɪliənt/,出色的,"a brilliant idea"
        """.trimIndent()

        val drafts = WordbookCsv.toDrafts(CsvParser.parse(text))

        assertEquals(2, drafts.size)
        assertEquals("abandon", drafts[0].term)
        assertEquals("放弃", drafts[0].meaning)
        assertEquals("əˈbændən", drafts[0].phonetic)
        assertEquals("他放弃了这个计划", drafts[0].example)
    }

    @Test
    fun `识别英文表头且列顺序可乱`() {
        val text = "meaning,word\n释义,apple"

        val drafts = WordbookCsv.toDrafts(CsvParser.parse(text))

        assertEquals(1, drafts.size)
        assertEquals("apple", drafts[0].term)
        assertEquals("释义", drafts[0].meaning)
    }

    @Test
    fun `没有表头时取前两列`() {
        val text = "alpha,阿尔法\nbeta,贝塔"

        val drafts = WordbookCsv.toDrafts(CsvParser.parse(text))

        assertEquals(2, drafts.size)
        assertEquals("alpha", drafts[0].term)
        assertEquals("阿尔法", drafts[0].meaning)
    }

    @Test
    fun `引号内的逗号与换行不会被切断`() {
        val text = "word,meaning\n\"take, off\",起飞\n\"line one\nline two\",两行释义"

        val rows = CsvParser.parse(text)

        assertEquals(3, rows.size)
        assertEquals("take, off", rows[1][0])
        assertEquals("line one\nline two", rows[2][0])
    }

    @Test
    fun `重复单词只保留一次`() {
        val text = "word,meaning\napple,苹果\nApple,苹果\napricot,杏"

        val drafts = WordbookCsv.toDrafts(CsvParser.parse(text))

        assertEquals(2, drafts.size)
    }

    @Test
    fun `CRLF 换行与分号分隔`() {
        val text = "单词;释义\r\napple;苹果\r\npear;梨\r\n"

        val rows = CsvParser.parse(text)

        assertEquals(3, rows.size)
        assertEquals(listOf("apple", "苹果"), rows[1])
    }

    @Test
    fun `GBK 编码能被正确解码`() {
        val raw = "单词,释义\napple,苹果".toByteArray(Charset.forName("GBK"))

        val text = CsvTextDecoder.decode(raw)

        assertEquals("单词,释义\napple,苹果", text)
        assertEquals(1, WordbookCsv.toDrafts(CsvParser.parse(text)).size)
    }

    @Test
    fun `UTF8 带 BOM 时不会把 BOM 带进首列`() {
        val body = "word,meaning\napple,苹果".toByteArray(Charsets.UTF_8)
        val withBom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + body

        val drafts = WordbookCsv.toDrafts(CsvParser.parse(CsvTextDecoder.decode(withBom)))

        assertEquals(1, drafts.size)
        assertEquals("apple", drafts[0].term)
    }

    @Test
    fun `没有可用列时映射为空`() {
        assertNull(WordbookCsv.detectMapping(listOf("col1", "col2")))
    }

    @Test
    fun `兜底排程_忘记会重置为一天并累计失误`() {
        val previous = com.vocabulary.app.data.db.ReviewStateEntity(
            wordId = 1L,
            intervalDays = 20,
            reps = 5,
            lapses = 1
        )

        val next = FallbackScheduler.next(wordId = 1L, previous = previous, rating = 1, now = 0L)

        assertEquals(1, next.intervalDays)
        assertEquals(2, next.lapses)
        assertEquals(6, next.reps)
    }

    @Test
    fun `兜底排程_简单会按倍数拉长间隔`() {
        val previous = com.vocabulary.app.data.db.ReviewStateEntity(
            wordId = 1L,
            intervalDays = 7,
            reps = 3
        )

        val next = FallbackScheduler.next(wordId = 1L, previous = previous, rating = 4, now = 0L)

        assertEquals(21, next.intervalDays)
    }
}
