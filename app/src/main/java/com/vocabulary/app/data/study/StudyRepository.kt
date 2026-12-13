package com.vocabulary.app.data.study

import androidx.room.withTransaction
import com.vocabulary.app.data.db.ReviewLogEntity
import com.vocabulary.app.data.db.ReviewStateEntity
import com.vocabulary.app.data.db.VocabDatabase
import com.vocabulary.app.data.db.WordEntity
import java.time.LocalDate

/** 学习队列里的一张卡 */
data class StudyCard(
    val wordId: Long,
    val wordbookId: Long,
    val term: String,
    val meaning: String,
    val phonetic: String?,
    val example: String?,
    /** 来自 Agent 写的今日计划时非空，用于回写完成状态 */
    val planDate: String?
)

object StudyDefaults {
    const val DAILY_LIMIT = 20
}

/**
 * Agent 未介入时的兜底排程。
 * 这里只保证 App 离线可用，一旦 Agent 写入计划就以计划为准。
 */
object FallbackScheduler {

    fun intervalDays(previous: ReviewStateEntity?, rating: Int): Int {
        val base = previous?.intervalDays ?: 0
        return when (rating) {
            1 -> 1
            2 -> 2
            3 -> maxOf(4, (base * 2).coerceAtMost(60))
            4 -> maxOf(7, (base * 3).coerceAtMost(120))
            else -> 4
        }
    }

    fun next(wordId: Long, previous: ReviewStateEntity?, rating: Int, now: Long): ReviewStateEntity {
        val interval = intervalDays(previous, rating)
        return ReviewStateEntity(
            wordId = wordId,
            dueAt = now + interval * DAY_MILLIS,
            intervalDays = interval,
            reps = (previous?.reps ?: 0) + 1,
            lapses = (previous?.lapses ?: 0) + if (rating == 1) 1 else 0,
            lastRating = rating,
            lastReviewedAt = now
        )
    }

    private const val DAY_MILLIS = 24L * 60 * 60 * 1000
}

class StudyRepository(private val database: VocabDatabase) {

    /**
     * 组队列：优先用 Agent 写入的今日计划，没有计划时用兜底规则。
     * wordbookId 为 null 表示跨全部词书。
     */
    suspend fun buildQueue(wordbookId: Long?, limit: Int = StudyDefaults.DAILY_LIMIT): List<StudyCard> {
        val today = LocalDate.now().toString()
        val planCards = loadPlanCards(today, wordbookId)
        if (planCards.isNotEmpty()) return planCards

        return database.wordDao()
            .queryFallbackQueue(wordbookId, System.currentTimeMillis(), limit)
            .map { it.toCard(planDate = null) }
    }

    private suspend fun loadPlanCards(today: String, wordbookId: Long?): List<StudyCard> {
        val items = database.planDao().getPendingItems(today)
        if (items.isEmpty()) return emptyList()

        val words = database.wordDao()
            .getByIds(items.map { it.wordId })
            .associateBy { it.id }

        return items.mapNotNull { item ->
            val word = words[item.wordId] ?: return@mapNotNull null
            if (wordbookId != null && word.wordbookId != wordbookId) return@mapNotNull null
            word.toCard(planDate = today)
        }
    }

    suspend fun submitRating(card: StudyCard, rating: Int, elapsedMs: Long) {
        val now = System.currentTimeMillis()
        database.withTransaction {
            database.reviewLogDao().insert(
                ReviewLogEntity(
                    wordId = card.wordId,
                    rating = rating,
                    reviewedAt = now,
                    elapsedMs = elapsedMs,
                    planDate = card.planDate
                )
            )
            val previous = database.reviewStateDao().getByWord(card.wordId)
            val next = FallbackScheduler.next(card.wordId, previous, rating, now)
            database.reviewStateDao().upsert(next)

            card.planDate?.let { date ->
                database.planDao().markItemDone(date, card.wordId, now)
            }
        }
    }

    /**
     * 按词 ID 提交评分，供局域网接口（Agent）调用。
     * 词不存在返回 null；若该词在今天的计划里，会顺带把计划项标记为完成。
     */
    suspend fun submitRating(wordId: Long, rating: Int, elapsedMs: Long): ReviewStateEntity? {
        val card = loadCard(wordId) ?: return null
        submitRating(card, rating, elapsedMs)
        return database.reviewStateDao().getByWord(wordId)
    }

    /** 按词 ID 组装单张卡；planDate 只在今天计划包含该词时非空 */
    suspend fun loadCard(wordId: Long): StudyCard? {
        val word = database.wordDao().getById(wordId) ?: return null
        val today = LocalDate.now().toString()
        val planned = database.planDao().getItems(today).any { it.wordId == wordId }
        return word.toCard(planDate = if (planned) today else null)
    }

    private fun WordEntity.toCard(planDate: String?) = StudyCard(
        wordId = id,
        wordbookId = wordbookId,
        term = term,
        meaning = meaning,
        phonetic = phonetic,
        example = example,
        planDate = planDate
    )
}
