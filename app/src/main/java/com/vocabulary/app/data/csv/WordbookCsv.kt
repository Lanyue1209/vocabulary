package com.vocabulary.app.data.csv

/** CSV 列到词条字段的映射，索引对应当前文件的列位置 */
data class ColumnMapping(
    val term: Int,
    val meaning: Int,
    val phonetic: Int? = null,
    val example: Int? = null
)

/** 解析后待入库的词条 */
data class WordDraft(
    val term: String,
    val meaning: String,
    val phonetic: String? = null,
    val example: String? = null
)

/**
 * 词书 CSV 的表头识别与词条抽取。
 * 尽量兼容中英文表头，识别不到表头时退回"第一列单词、第二列释义"的常见格式。
 */
object WordbookCsv {

    private val TERM_ALIASES = setOf(
        "word", "term", "spelling", "headword",
        "单词", "词汇", "词条", "英文", "词语"
    )
    private val MEANING_ALIASES = setOf(
        "meaning", "definition", "def", "translation",
        "释义", "中文", "翻译", "意思", "解释", "词义"
    )
    private val PHONETIC_ALIASES = setOf(
        "phonetic", "pronunciation", "ipa", "音标", "发音", "读音"
    )
    private val EXAMPLE_ALIASES = setOf(
        "example", "sentence", "例句", "例子", "示例", "造句"
    )

    fun detectMapping(header: List<String>): ColumnMapping? {
        val normalized = header.map { normalize(it) }
        val term = normalized.indexOfFirst { it in TERM_ALIASES }
        val meaning = normalized.indexOfFirst { it in MEANING_ALIASES }
        if (term < 0 || meaning < 0) return null

        val phonetic = normalized.indexOfFirst { it in PHONETIC_ALIASES }
        val example = normalized.indexOfFirst { it in EXAMPLE_ALIASES }
        return ColumnMapping(
            term = term,
            meaning = meaning,
            phonetic = phonetic.takeIf { it >= 0 && it != term && it != meaning },
            example = example.takeIf {
                it >= 0 && it != term && it != meaning && it != phonetic
            }
        )
    }

    fun toDrafts(rows: List<List<String>>): List<WordDraft> {
        if (rows.isEmpty()) return emptyList()

        val headerMapping = detectMapping(rows.first())
        val mapping = headerMapping ?: ColumnMapping(term = 0, meaning = 1)
        val dataRows = if (headerMapping != null) rows.drop(1) else rows

        val seen = HashSet<String>()
        val drafts = ArrayList<WordDraft>(dataRows.size)
        for (row in dataRows) {
            val term = row.cell(mapping.term)
            if (term.isEmpty()) continue
            if (!seen.add(term.lowercase())) continue

            drafts.add(
                WordDraft(
                    term = term,
                    meaning = row.cell(mapping.meaning),
                    phonetic = mapping.phonetic?.let { row.cell(it) }?.let { cleanPhonetic(it) },
                    example = mapping.example?.let { row.cell(it) }?.takeIf { it.isNotEmpty() }
                )
            )
        }
        return drafts
    }

    /** 音标列常写成 /.../ 或 [...],界面会再包一层斜杠,这里先剥掉避免重复 */
    private fun cleanPhonetic(raw: String): String? {
        val cleaned = raw.trim().trim('/', '[', ']', '【', '】', ' ')
        return cleaned.takeIf { it.isNotEmpty() }
    }

    private fun normalize(raw: String): String =
        raw.trim().lowercase().replace(" ", "").replace("\u3000", "")

    private fun List<String>.cell(index: Int): String =
        if (index >= 0 && index < size) this[index].trim() else ""
}
