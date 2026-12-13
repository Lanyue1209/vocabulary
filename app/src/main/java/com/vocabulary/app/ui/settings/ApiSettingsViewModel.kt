package com.vocabulary.app.ui.settings

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import com.vocabulary.app.api.LanAddress
import com.vocabulary.app.data.SettingsStore
import com.vocabulary.app.service.LocalApiService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class ApiSettingsState(
    val token: String = "",
    val port: Int = SettingsStore.DEFAULT_PORT,
    val autoStopMinutes: Int = SettingsStore.DEFAULT_AUTO_STOP_MINUTES,
    val ip: String? = null,
    val tokenVisible: Boolean = false
)

class ApiSettingsViewModel(application: Application) : AndroidViewModel(application) {

    private val settings = SettingsStore(application)

    private val _state = MutableStateFlow(
        ApiSettingsState(
            token = settings.apiToken,
            port = settings.apiPort,
            autoStopMinutes = settings.autoStopMinutes,
            ip = LanAddress.currentIpv4()
        )
    )
    val state: StateFlow<ApiSettingsState> = _state.asStateFlow()

    fun refresh() {
        _state.update { it.copy(ip = LanAddress.currentIpv4()) }
    }

    fun setEnabled(enabled: Boolean) {
        val context = getApplication<Application>()
        if (enabled) LocalApiService.start(context) else LocalApiService.stop(context)
    }

    fun toggleTokenVisible() {
        _state.update { it.copy(tokenVisible = !it.tokenVisible) }
    }

    fun resetToken() {
        val newToken = settings.resetToken()
        _state.update { it.copy(token = newToken, tokenVisible = true) }
    }
}
