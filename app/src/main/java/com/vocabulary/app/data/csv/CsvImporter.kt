package com.vocabulary.app.data.csv

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import androidx.room.withTransaction
import com.vocabulary.app.data.db.VocabDatabase
import com.vocabulary.app.data.db.WordEntity
import com.vocabulary.app.data.db.WordbookEntity

data class ImportResult(
    val wordbookName: String,
    val imported: Int,
    val skipped: Int
)

/** 把用户选中的 CSV 文件读成词书并写入数据库 */
class CsvImporter(
    private val resolver: ContentResolver,
    private val database: VocabDatabase
) {

    suspend fun import(uri: Uri): ImportResult {
        val bytes = resolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw IllegalStateException("无法读取所选文件")

        val text = CsvTextDecoder.decode(bytes)
        val drafts = WordbookCsv.toDrafts(CsvParser.parse(text))
        if (drafts.isEmpty()) {
            throw IllegalStateException("没有解析到词条，请检查文件是否为 CSV 且包含单词列")
        }

        val displayName = queryDisplayName(uri)
        val sheetName = displayName.substringBeforeLast('.').ifBlank { "导入词书" }

        return database.withTransaction {
            val wordbookId = database.wordbookDao().insert(
                WordbookEntity(name = sheetName, sourceFile = displayName)
            )
            val rowIds = database.wordDao().insertAll(
                drafts.map { draft ->
                    WordEntity(
                        wordbookId = wordbookId,
                        term = draft.term,
                        meaning = draft.meaning,
                        phonetic = draft.phonetic,
                        example = draft.example
                    )
                }
            )
            val imported = rowIds.count { it != -1L }
            ImportResult(
                wordbookName = sheetName,
                imported = imported,
                skipped = drafts.size - imported
            )
        }
    }

    private fun queryDisplayName(uri: Uri): String {
        val projection = arrayOf(OpenableColumns.DISPLAY_NAME)
        resolver.query(uri, projection, null, null, null)?.use { cursor ->
            val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (index >= 0 && cursor.moveToFirst()) {
                val name = cursor.getString(index)
                if (!name.isNullOrBlank()) return name
            }
        }
        return uri.lastPathSegment ?: "导入词书"
    }
}
