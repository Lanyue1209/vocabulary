package com.vocabulary.app.api

import com.vocabulary.app.data.db.VocabDatabase
import com.vocabulary.app.data.study.StudyRepository
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.withCharset
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import java.security.MessageDigest
import java.time.LocalDate
import java.time.format.DateTimeParseException

private val ApiJson = Json {
    prettyPrint = true
    encodeDefaults = true
    ignoreUnknownKeys = true
}

/**
 * 局域网 API。
 * 只绑定在本机 0.0.0.0，所有 api 路由的请求都必须带 Bearer token。
 * 读接口供 Agent 了解进度，写接口（review / plan）让 Agent 能安排复习。
 */
class LocalApiServer(
    private val database: VocabDatabase,
    private val token: String,
    private val port: Int,
    private val version: String
) {

    private val study = StudyRepository(database)

    @Volatile
    var lastRequestAt: Long = System.currentTimeMillis()
        private set

    private var engine: EmbeddedServer<*, *>? = null

    @Synchronized
    fun start() {
        if (engine != null) return
        lastRequestAt = System.currentTimeMillis()
        engine = embeddedServer(CIO, port = port, host = "0.0.0.0") {
            install(ContentNegotiation) {
                json(
                    ApiJson,
                    contentType = ContentType.Application.Json.withCharset(Charsets.UTF_8)
                )
            }
            routing { apiRoutes() }
        }.start(wait = false)
    }

    @Synchronized
    fun stop() {
        engine?.stop(gracePeriodMillis = 300, timeoutMillis = 800)
        engine = null
    }

    private fun Route.apiRoutes() {
        route("/api") {
            get("/health") {
                if (!call.guard()) return@get
                call.respond(
                    HealthDto(
                        status = "ok",
                        date = LocalDate.now().toString(),
                        wordbooks = database.wordbookDao().getSummaries().size,
                        words = database.wordDao().countAll(),
                        version = version
                    )
                )
            }

            get("/wordbooks") {
                if (!call.guard()) return@get
                call.respond(
                    database.wordbookDao().getSummaries().map {
                        WordbookDto(it.id, it.name, it.wordCount, it.createdAt)
                    }
                )
            }

            get("/plan/today") {
                if (!call.guard()) return@get
                val date = call.request.queryParameters["date"] ?: LocalDate.now().toString()
                call.respond(buildPlan(date))
            }

            get("/due") {
                if (!call.guard()) return@get
                val limit = call.request.queryParameters["limit"]?.toIntOrNull() ?: 20
                val wordbookId = call.request.queryParameters["wordbookId"]?.toLongOrNull()
                val words = database.wordDao()
                    .queryFallbackQueue(wordbookId, System.currentTimeMillis(), limit.coerceIn(1, 500))

                call.respond(
                    words.map {
                        WordDto(
                            id = it.id,
                            wordbookId = it.wordbookId,
                            term = it.term,
                            meaning = it.meaning,
                            phonetic = it.phonetic,
                            example = it.example
                        )
                    }
                )
            }

            get("/words/{id}") {
                if (!call.guard()) return@get
                val id = call.parameters["id"]?.toLongOrNull()
                if (id == null) {
                    call.respond(HttpStatusCode.BadRequest, ErrorDto("invalid word id"))
                    return@get
                }
                val word = database.wordDao().getById(id)
                if (word == null) {
                    call.respond(HttpStatusCode.NotFound, ErrorDto("word not found"))
                    return@get
                }
                val state = database.reviewStateDao().getByWord(id)
                call.respond(
                    WordDto(
                        id = word.id,
                        wordbookId = word.wordbookId,
                        term = word.term,
                        meaning = word.meaning,
                        phonetic = word.phonetic,
                        example = word.example,
                        dueAt = state?.dueAt,
                        reps = state?.reps ?: 0,
                        lapses = state?.lapses ?: 0,
                        lastRating = state?.lastRating
                    )
                )
            }

            get("/stats") {
                if (!call.guard()) return@get
                val days = (call.request.queryParameters["days"]?.toIntOrNull() ?: 7).coerceIn(1, 365)
                val now = System.currentTimeMillis()
                val from = now - days * DAY_MILLIS
                val counts = database.reviewLogDao().ratingCounts(from, now).associate { it.rating to it.count }
                val total = counts.values.sum()
                val forget = counts[1] ?: 0

                call.respond(
                    StatsDto(
                        days = days,
                        reviews = total,
                        byRating = mapOf(
                            "forget" to (counts[1] ?: 0),
                            "hard" to (counts[2] ?: 0),
                            "good" to (counts[3] ?: 0),
                            "easy" to (counts[4] ?: 0)
                        ),
                        recallRate = if (total == 0) 0.0 else (total - forget).toDouble() / total
                    )
                )
            }

            /** 写入一次评分：落 review_log、更新 review_state，若在今日计划内则标记完成 */
            post("/review") {
                if (!call.guard()) return@post
                val body = call.receiveOrNull<ReviewRequest>()
                if (body == null) {
                    call.respond(HttpStatusCode.BadRequest, ErrorDto("invalid json body"))
                    return@post
                }
                if (body.rating !in 1..4) {
                    call.respond(HttpStatusCode.BadRequest, ErrorDto("rating must be 1..4"))
                    return@post
                }
                val state = study.submitRating(
                    wordId = body.wordId,
                    rating = body.rating,
                    elapsedMs = (body.elapsedMs ?: 0L).coerceAtLeast(0L)
                )
                if (state == null) {
                    call.respond(HttpStatusCode.NotFound, ErrorDto("word not found"))
                    return@post
                }
                call.respond(
                    ReviewResultDto(
                        wordId = body.wordId,
                        dueAt = state.dueAt,
                        intervalDays = state.intervalDays,
                        reps = state.reps,
                        lapses = state.lapses,
                        lastRating = state.lastRating ?: body.rating
                    )
                )
            }

            /** 整体覆盖某天计划；source 固定为 agent */
            post("/plan") {
                if (!call.guard()) return@post
                val body = call.receiveOrNull<PlanRequest>()
                if (body == null) {
                    call.respond(HttpStatusCode.BadRequest, ErrorDto("invalid json body"))
                    return@post
                }
                val date = body.date ?: LocalDate.now().toString()
                if (!isIsoDate(date)) {
                    call.respond(HttpStatusCode.BadRequest, ErrorDto("date must be YYYY-MM-DD"))
                    return@post
                }
                if (body.wordIds.isEmpty()) {
                    call.respond(HttpStatusCode.BadRequest, ErrorDto("wordIds must not be empty"))
                    return@post
                }
                if (body.wordIds.size > MAX_PLAN_ITEMS) {
                    call.respond(
                        HttpStatusCode.BadRequest,
                        ErrorDto("wordIds exceeds $MAX_PLAN_ITEMS items")
                    )
                    return@post
                }
                val distinct = body.wordIds.distinct()
                val known = database.wordDao().getByIds(distinct).map { it.id }.toSet()
                val missing = distinct.filterNot { it in known }
                if (missing.isNotEmpty()) {
                    call.respond(
                        HttpStatusCode.BadRequest,
                        ErrorDto("unknown wordIds: ${missing.joinToString(",")}")
                    )
                    return@post
                }
                database.planDao().replacePlan(
                    date = date,
                    source = "agent",
                    note = body.note,
                    wordIds = distinct
                )
                call.respond(buildPlan(date))
            }
        }
    }

    /** 汇总某天的计划与词条内容 */
    private suspend fun buildPlan(date: String): PlanDto {
        val plan = database.planDao().getPlan(date)
        val items = database.planDao().getItems(date)
        val words = database.wordDao()
            .getByIds(items.map { it.wordId })
            .associateBy { it.id }

        return PlanDto(
            date = date,
            source = plan?.source,
            createdAt = plan?.createdAt,
            items = items.mapNotNull { item ->
                words[item.wordId]?.let { word ->
                    PlanItemDto(
                        orderIndex = item.orderIndex,
                        wordId = word.id,
                        term = word.term,
                        meaning = word.meaning,
                        done = item.done
                    )
                }
            }
        )
    }

    private fun isIsoDate(value: String): Boolean = try {
        LocalDate.parse(value)
        true
    } catch (_: DateTimeParseException) {
        false
    }

    /** 记录活跃时间并校验 token；未通过时已写入 401 响应 */
    private suspend fun ApplicationCall.guard(): Boolean {
        lastRequestAt = System.currentTimeMillis()
        val header = request.headers[HttpHeaders.Authorization]
        val expected = "Bearer $token"
        val passed = header != null &&
            MessageDigest.isEqual(header.toByteArray(), expected.toByteArray())
        if (!passed) respond(HttpStatusCode.Unauthorized, ErrorDto("unauthorized"))
        return passed
    }

    /** 解析 JSON 请求体；格式错误返回 null，协程取消继续向上抛 */
    private suspend inline fun <reified T : Any> ApplicationCall.receiveOrNull(): T? = try {
        receive<T>()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    companion object {
        private const val DAY_MILLIS = 24L * 60 * 60 * 1000
        private const val MAX_PLAN_ITEMS = 500
    }
}
