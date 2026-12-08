package com.findback.app.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.findback.app.core.network.NetworkMonitor
import com.findback.app.data.local.Settings
import com.findback.app.data.local.SettingsStore
import com.findback.app.domain.repository.FindBackRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

@HiltViewModel
class AppViewModel @Inject constructor(
    val repository: FindBackRepository,
    private val store: SettingsStore,
    network: NetworkMonitor,
) : ViewModel() {

    val state = repository.state

    private val _area = MutableStateFlow<Pair<Double, Double>?>(null)
    val area = _area.asStateFlow()

    fun selectArea(lat: Double, lon: Double) {
        if (lat.isFinite() && lon.isFinite() && lat in -90.0..90.0 && lon in -180.0..180.0) {
            _area.value = lat to lon
        }
    }

    val settings = store.flow.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        Settings(),
    )

    val online = network.online.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        true,
    )

    private val _busy = MutableStateFlow(false)
    val busy = _busy.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error = _error.asStateFlow()

    private val _routes = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val routes = _routes.asSharedFlow()

    init {
        action { repository.initialize() }
    }

    fun clearError() {
        _error.value = null
    }

    fun message(text: String) {
        _error.value = text
    }

    fun navigate(route: String) {
        _routes.tryEmit(route)
    }

    fun action(block: suspend () -> Unit) {
        if (_busy.value) return
        _busy.value = true
        _error.value = null
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { block() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _error.value = e.message?.take(300) ?: "Something went wrong. Please try again."
            } finally {
                _busy.value = false
            }
        }
    }

    fun updateSettings(value: Settings) {
        viewModelScope.launch { store.update(value) }
    }

    fun recentSearch(query: String) {
        if (query.isNotBlank()) {
            updateSettings(
                settings.value.copy(
                    recent = (listOf(query.trim()) + settings.value.recent).distinct().take(8),
                ),
            )
        }
    }
}
