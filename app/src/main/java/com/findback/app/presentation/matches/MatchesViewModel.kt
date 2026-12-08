package com.findback.app.presentation.matches

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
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

data class MatchesUiState(
    val filter: String = "All",
    val isRefreshing: Boolean = false,
    val error: String? = null,
)

@HiltViewModel
class MatchesViewModel @Inject constructor(
    private val repository: FindBackRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(MatchesUiState())
    val uiState = _uiState.asStateFlow()

    fun selectFilter(filter: String) {
        _uiState.update { it.copy(filter = filter) }
    }

    fun refreshMatches() {
        if (_uiState.value.isRefreshing) return
        viewModelScope.launch {
            _uiState.update { it.copy(isRefreshing = true, error = null) }
            try {
                withContext(Dispatchers.IO) { repository.refreshMatches() }
                _uiState.update { it.copy(isRefreshing = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isRefreshing = false,
                        error = e.message?.take(240) ?: "Không thể làm mới gợi ý lúc này.",
                    )
                }
            }
        }
    }

    fun clearError() {
        _uiState.update { it.copy(error = null) }
    }
}
