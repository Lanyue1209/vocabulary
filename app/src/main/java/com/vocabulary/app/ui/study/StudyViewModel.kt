package com.vocabulary.app.ui.study

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.vocabulary.app.VocabApp
import com.vocabulary.app.data.study.StudyCard
import com.vocabulary.app.data.study.StudyRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class StudyUiState(
    val loading: Boolean = true,
    val cards: List<StudyCard> = emptyList(),
    val index: Int = 0,
    val revealed: Boolean = false,
    val finished: Boolean = false,
    val error: String? = null,
    /** 下标 0..3 对应 忘记 / 困难 / 一般 / 简单 */
    val ratingCounts: List<Int> = listOf(0, 0, 0, 0)
) {
    val current: StudyCard? get() = cards.getOrNull(index)
    val total: Int get() = cards.size
}

class StudyViewModel(
    application: Application,
    private val wordbookId: Long?
) : AndroidViewModel(application) {

    private val repository = StudyRepository((application as VocabApp).database)
    private val _state = MutableStateFlow(StudyUiState())
    val state: StateFlow<StudyUiState> = _state.asStateFlow()

    private var cardShownAt = 0L

    init {
        load()
    }

    fun load() {
        viewModelScope.launch {
            _state.value = StudyUiState(loading = true)
            runCatching { withContext(Dispatchers.IO) { repository.buildQueue(wordbookId) } }
                .onSuccess { cards ->
                    _state.value = StudyUiState(
                        loading = false,
                        cards = cards,
                        finished = cards.isEmpty()
                    )
                    cardShownAt = System.currentTimeMillis()
                }
                .onFailure { error ->
                    _state.value = StudyUiState(
                        loading = false,
                        error = error.message ?: "加载失败"
                    )
                }
        }
    }

    fun reveal() {
        _state.update { if (it.revealed) it else it.copy(revealed = true) }
    }

    fun rate(rating: Int) {
        val card = _state.value.current ?: return
        val elapsedMs = System.currentTimeMillis() - cardShownAt

        _state.update { state ->
            val counts = state.ratingCounts.toMutableList()
            counts[rating - 1] = counts[rating - 1] + 1
            val nextIndex = state.index + 1
            state.copy(
                index = nextIndex,
                revealed = false,
                ratingCounts = counts,
                finished = nextIndex >= state.cards.size
            )
        }

        // 用户可能在写入前退出页面，用 NonCancellable 保证这次评分不丢
        viewModelScope.launch(Dispatchers.IO + NonCancellable) {
            repository.submitRating(card, rating, elapsedMs)
        }
        cardShownAt = System.currentTimeMillis()
    }
}
