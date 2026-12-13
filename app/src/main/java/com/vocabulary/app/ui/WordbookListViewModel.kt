package com.vocabulary.app.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.vocabulary.app.VocabApp
import com.vocabulary.app.data.csv.CsvImporter
import com.vocabulary.app.data.db.WordbookSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ImportUiState(
    val importing: Boolean = false,
    val message: String? = null
)

class WordbookListViewModel(application: Application) : AndroidViewModel(application) {

    private val database = (application as VocabApp).database

    val wordbooks: StateFlow<List<WordbookSummary>> = database.wordbookDao()
        .observeSummaries()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val totalWords: StateFlow<Int> = database.wordDao()
        .observeTotalCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    private val _importState = MutableStateFlow(ImportUiState())
    val importState: StateFlow<ImportUiState> = _importState.asStateFlow()

    fun importCsv(uri: Uri) {
        if (_importState.value.importing) return
        _importState.value = ImportUiState(importing = true)

        viewModelScope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    CsvImporter(
                        resolver = getApplication<Application>().contentResolver,
                        database = database
                    ).import(uri)
                }
            }

            _importState.value = ImportUiState(
                importing = false,
                message = result.fold(
                    onSuccess = { summary ->
                        buildString {
                            append("已导入《${summary.wordbookName}》${summary.imported} 个词条")
                            if (summary.skipped > 0) append("，跳过重复 ${summary.skipped} 个")
                        }
                    },
                    onFailure = { error -> error.message ?: "导入失败" }
                )
            )
        }
    }

    fun consumeMessage() {
        _importState.update { it.copy(message = null) }
    }
}
