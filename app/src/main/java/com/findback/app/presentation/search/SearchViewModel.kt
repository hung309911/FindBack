package com.findback.app.presentation.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.findback.app.domain.model.RagQueryFilters
import com.findback.app.domain.model.RagSearchResult
import com.findback.app.domain.repository.FindBackRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class SearchUiState(
    val isAskingRag: Boolean = false,
    val ragResult: RagSearchResult? = null,
    val ragError: String? = null,
)

/**
 * Dedicated ViewModel for Search and Hybrid RAG Assistant queries, decoupled from
 * [com.findback.app.presentation.AppViewModel]'s global busy lock.
 */
@HiltViewModel
class SearchViewModel @Inject constructor(
    private val repository: FindBackRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(SearchUiState())
    val uiState = _uiState.asStateFlow()

    fun askRag(query: String, filters: RagQueryFilters) {
        val trimmed = query.trim()
        if (trimmed.length < 2) {
            _uiState.update {
                it.copy(
                    ragError = if (filters.language == "en") {
                        "Enter at least 2 characters to ask the AI assistant."
                    } else {
                        "Nhập ít nhất 2 ký tự để hỏi trợ lý tìm đồ AI."
                    },
                )
            }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isAskingRag = true, ragError = null) }
            try {
                val result = withContext(Dispatchers.IO) {
                    repository.ragSearch(trimmed, filters)
                }
                _uiState.update {
                    it.copy(isAskingRag = false, ragResult = result, ragError = null)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isAskingRag = false,
                        ragError = e.message?.take(240)
                            ?: "Không thể kết nối trợ lý RAG lúc này. Hãy thử lại.",
                    )
                }
            }
        }
    }

    fun clearRagResult() {
        _uiState.value = SearchUiState()
    }
}
