package com.vocabulary.app.api

import kotlinx.serialization.Serializable

@Serializable
data class HealthDto(
    val status: String,
    val date: String,
    val wordbooks: Int,
    val words: Int,
    val version: String
)

@Serializable
data class WordbookDto(
    val id: Long,
    val name: String,
    val wordCount: Int,
    val createdAt: Long
)

@Serializable
data class WordDto(
    val id: Long,
    val wordbookId: Long,
    val term: String,
    val meaning: String,
    val phonetic: String? = null,
    val example: String? = null,
    val dueAt: Long? = null,
    val reps: Int = 0,
    val lapses: Int = 0,
    val lastRating: Int? = null
)

@Serializable
data class PlanItemDto(
    val orderIndex: Int,
    val wordId: Long,
    val term: String,
    val meaning: String,
    val done: Boolean
)

@Serializable
data class PlanDto(
    val date: String,
    /** app 表示兜底生成，agent 表示由 Agent 写入，null 表示当天没有计划 */
    val source: String? = null,
    val createdAt: Long? = null,
    val items: List<PlanItemDto> = emptyList()
)

@Serializable
data class StatsDto(
    val days: Int,
    val reviews: Int,
    /** 键为 forget / hard / good / easy */
    val byRating: Map<String, Int>,
    /** 非"忘记"的比例，0..1 */
    val recallRate: Double
)

@Serializable
data class ErrorDto(val error: String)

@Serializable
data class ReviewRequest(
    val wordId: Long,
    /** 1 忘记 / 2 困难 / 3 一般 / 4 简单 */
    val rating: Int,
    val elapsedMs: Long? = null
)

@Serializable
data class ReviewResultDto(
    val wordId: Long,
    val dueAt: Long,
    val intervalDays: Int,
    val reps: Int,
    val lapses: Int,
    val lastRating: Int
)

@Serializable
data class PlanRequest(
    /** 省略表示今天，格式 YYYY-MM-DD */
    val date: String? = null,
    /** 按顺序排列的词条 ID，会整体覆盖当天已有计划 */
    val wordIds: List<Long>,
    val note: String? = null
)
