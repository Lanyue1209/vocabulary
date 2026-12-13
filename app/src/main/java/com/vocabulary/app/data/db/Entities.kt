package com.vocabulary.app.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** 词书：一本词书对应一个导入来源 */
@Entity(tableName = "wordbook")
data class WordbookEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val sourceFile: String? = null,
    val createdAt: Long = System.currentTimeMillis()
)

/** 词条：同一本词书内单词唯一 */
@Entity(
    tableName = "word",
    foreignKeys = [
        ForeignKey(
            entity = WordbookEntity::class,
            parentColumns = ["id"],
            childColumns = ["wordbookId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["wordbookId", "term"], unique = true),
        Index(value = ["wordbookId"])
    ]
)
data class WordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val wordbookId: Long,
    val term: String,
    val meaning: String,
    val phonetic: String? = null,
    val example: String? = null,
    val tags: String? = null,
    val createdAt: Long = System.currentTimeMillis()
)

/**
 * 单个词的排程状态。
 * 这里只存"事实"，具体间隔由 Agent 决定；dueAt 为 0 表示尚未被安排。
 */
@Entity(
    tableName = "review_state",
    foreignKeys = [
        ForeignKey(
            entity = WordEntity::class,
            parentColumns = ["id"],
            childColumns = ["wordId"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class ReviewStateEntity(
    @PrimaryKey val wordId: Long,
    val dueAt: Long = 0,
    val intervalDays: Int = 0,
    val reps: Int = 0,
    val lapses: Int = 0,
    val lastRating: Int? = null,
    val lastReviewedAt: Long? = null
)

/** 每次评分的原始记录，是统计与 Agent 判断的依据 */
@Entity(
    tableName = "review_log",
    foreignKeys = [
        ForeignKey(
            entity = WordEntity::class,
            parentColumns = ["id"],
            childColumns = ["wordId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["wordId"]), Index(value = ["reviewedAt"])]
)
data class ReviewLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val wordId: Long,
    /** 1 忘记 / 2 困难 / 3 一般 / 4 简单 */
    val rating: Int,
    val reviewedAt: Long = System.currentTimeMillis(),
    val elapsedMs: Long = 0,
    /** 属于哪一天的复习计划，格式 yyyy-MM-dd */
    val planDate: String? = null
)

/** 某一天的复习计划，可由 App 兜底生成，也可由 Agent 写入覆盖 */
@Entity(tableName = "daily_plan")
data class DailyPlanEntity(
    @PrimaryKey val date: String,
    val source: String = "app",
    val note: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "plan_item",
    primaryKeys = ["date", "wordId"],
    foreignKeys = [
        ForeignKey(
            entity = DailyPlanEntity::class,
            parentColumns = ["date"],
            childColumns = ["date"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = WordEntity::class,
            parentColumns = ["id"],
            childColumns = ["wordId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["date"]), Index(value = ["wordId"])]
)
data class PlanItemEntity(
    val date: String,
    val wordId: Long,
    val orderIndex: Int,
    val done: Boolean = false,
    val doneAt: Long? = null
)

/** 笔记：可挂到具体单词，也可作为独立记录 */
@Entity(
    tableName = "note",
    foreignKeys = [
        ForeignKey(
            entity = WordEntity::class,
            parentColumns = ["id"],
            childColumns = ["wordId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["wordId"])]
)
data class NoteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val wordId: Long? = null,
    val content: String,
    val createdAt: Long = System.currentTimeMillis()
)

/** 词书列表展示用的聚合结果 */
data class WordbookSummary(
    val id: Long,
    val name: String,
    val createdAt: Long,
    val wordCount: Int
)
