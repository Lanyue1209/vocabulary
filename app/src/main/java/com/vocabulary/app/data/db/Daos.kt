package com.vocabulary.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface WordbookDao {

    @Query(
        """
        SELECT wb.id AS id, wb.name AS name, wb.createdAt AS createdAt, COUNT(w.id) AS wordCount
        FROM wordbook wb LEFT JOIN word w ON w.wordbookId = wb.id
        GROUP BY wb.id, wb.name, wb.createdAt
        ORDER BY wb.createdAt DESC
        """
    )
    fun observeSummaries(): Flow<List<WordbookSummary>>

    @Query(
        """
        SELECT wb.id AS id, wb.name AS name, wb.createdAt AS createdAt, COUNT(w.id) AS wordCount
        FROM wordbook wb LEFT JOIN word w ON w.wordbookId = wb.id
        GROUP BY wb.id, wb.name, wb.createdAt
        ORDER BY wb.createdAt DESC
        """
    )
    suspend fun getSummaries(): List<WordbookSummary>

    @Query("SELECT * FROM wordbook WHERE id = :id")
    suspend fun getById(id: Long): WordbookEntity?

    @Insert
    suspend fun insert(wordbook: WordbookEntity): Long

    @Query("DELETE FROM wordbook WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface WordDao {

    @Query("SELECT COUNT(*) FROM word")
    fun observeTotalCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM word")
    suspend fun countAll(): Int

    @Query("SELECT * FROM word WHERE wordbookId = :wordbookId ORDER BY id ASC")
    fun observeByWordbook(wordbookId: Long): Flow<List<WordEntity>>

    @Query("SELECT * FROM word WHERE id = :id")
    suspend fun getById(id: Long): WordEntity?

    @Query("SELECT * FROM word WHERE id IN (:ids)")
    suspend fun getByIds(ids: List<Long>): List<WordEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(words: List<WordEntity>): List<Long>

    /**
     * 兜底队列（Agent 未写入计划时使用）：先取到期词，再取从未安排过的新词。
     * wordbookId 为 null 表示跨全部词书。
     */
    @Query(
        """
        SELECT w.* FROM word w
        LEFT JOIN review_state rs ON rs.wordId = w.id
        WHERE (:wordbookId IS NULL OR w.wordbookId = :wordbookId)
          AND (rs.wordId IS NULL OR rs.dueAt <= :now)
        ORDER BY (rs.wordId IS NULL) ASC, rs.dueAt ASC, w.id ASC
        LIMIT :limit
        """
    )
    suspend fun queryFallbackQueue(wordbookId: Long?, now: Long, limit: Int): List<WordEntity>
}

@Dao
interface ReviewStateDao {

    @Upsert
    suspend fun upsert(state: ReviewStateEntity)

    @Query("SELECT * FROM review_state WHERE wordId = :wordId")
    suspend fun getByWord(wordId: Long): ReviewStateEntity?
}

@Dao
interface ReviewLogDao {

    @Insert
    suspend fun insert(log: ReviewLogEntity): Long

    @Query("SELECT COUNT(*) FROM review_log WHERE reviewedAt BETWEEN :from AND :to")
    suspend fun countInRange(from: Long, to: Long): Int

    @Query(
        """
        SELECT rating, COUNT(*) AS count FROM review_log
        WHERE reviewedAt BETWEEN :from AND :to
        GROUP BY rating
        """
    )
    suspend fun ratingCounts(from: Long, to: Long): List<RatingCount>
}

data class RatingCount(
    val rating: Int,
    val count: Int
)

@Dao
abstract class PlanDao {

    @Query("SELECT * FROM daily_plan WHERE date = :date")
    abstract suspend fun getPlan(date: String): DailyPlanEntity?

    @Query("SELECT * FROM plan_item WHERE date = :date ORDER BY orderIndex ASC")
    abstract fun observeItems(date: String): Flow<List<PlanItemEntity>>

    @Query("SELECT * FROM plan_item WHERE date = :date AND done = 0 ORDER BY orderIndex ASC")
    abstract suspend fun getPendingItems(date: String): List<PlanItemEntity>

    @Query("SELECT * FROM plan_item WHERE date = :date ORDER BY orderIndex ASC")
    abstract suspend fun getItems(date: String): List<PlanItemEntity>

    @Query("UPDATE plan_item SET done = 1, doneAt = :doneAt WHERE date = :date AND wordId = :wordId")
    abstract suspend fun markItemDone(date: String, wordId: Long, doneAt: Long)

    /**
     * 整体替换某天的计划：先清空旧计划项，再写入新计划与条目。
     * Agent 调 set_plan 时走这条路径，保证"覆盖"语义。
     *
     * 已经背过的词会保留完成状态：Agent 在用户学习途中改写计划时，
     * 不会把当天已评分的词重新变成待学。
     */
    @Transaction
    open suspend fun replacePlan(date: String, source: String, note: String?, wordIds: List<Long>) {
        val finished = getItems(date)
            .filter { it.done }
            .associate { it.wordId to (it.doneAt ?: 0L) }

        clearPlanItems(date)
        upsertPlan(DailyPlanEntity(date = date, source = source, note = note))
        insertItems(
            wordIds.mapIndexed { index, wordId ->
                val doneAt = finished[wordId]
                PlanItemEntity(
                    date = date,
                    wordId = wordId,
                    orderIndex = index,
                    done = doneAt != null,
                    doneAt = doneAt
                )
            }
        )
    }

    @Query("DELETE FROM plan_item WHERE date = :date")
    abstract suspend fun clearPlanItems(date: String)

    @Upsert
    abstract suspend fun upsertPlan(plan: DailyPlanEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun insertItems(items: List<PlanItemEntity>)
}

@Dao
interface NoteDao {

    @Insert
    suspend fun insert(note: NoteEntity): Long

    @Query("SELECT * FROM note WHERE wordId = :wordId ORDER BY createdAt DESC")
    suspend fun listByWord(wordId: Long): List<NoteEntity>
}
