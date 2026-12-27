package com.example.monitor

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

class SnoreMonitorViewModel(application: Application) : AndroidViewModel(application) {
    private val settingsRepository = MonitorSettingsRepository(application.applicationContext)
    private val notifier = SnoreAlertNotifier(application.applicationContext)

    val uiState: StateFlow<MonitorUiState> = SnoreMonitorStateHolder.state

    init {
        notifier.ensureChannelsCreated()
        viewModelScope.launch {
            settingsRepository.configFlow.collect { savedConfig ->
                SnoreMonitorStateHolder.updateConfig(savedConfig)
            }
        }
        viewModelScope.launch {
            settingsRepository.loggingEnabledFlow.collect { enabled ->
                SnoreMonitorStateHolder.setLoggingEnabled(enabled)
            }
        }
    }

    fun startMonitoring() {
        SnoreMonitorService.startMonitoring(getApplication())
    }

    fun stopMonitoring() {
        SnoreMonitorService.stopMonitoring(getApplication())
    }

    fun updateConsecutiveSnores(count: Int) {
        val current = uiState.value.config
        val updated = current.copy(consecutiveSnoresRequired = count).clamped()
        SnoreMonitorStateHolder.updateConfig(updated)
        viewModelScope.launch {
            settingsRepository.updateConsecutiveSnores(updated.consecutiveSnoresRequired)
        }
    }

    fun updateTimeWindowSeconds(seconds: Int) {
        val current = uiState.value.config
        val updated = current.copy(timeWindowSeconds = seconds).clamped()
        SnoreMonitorStateHolder.updateConfig(updated)
        viewModelScope.launch {
            settingsRepository.updateTimeWindowSeconds(updated.timeWindowSeconds)
        }
    }

    fun toggleLoggingEnabled() {
        val next = !uiState.value.isLoggingEnabled
        SnoreMonitorStateHolder.setLoggingEnabled(next)
        viewModelScope.launch {
            settingsRepository.updateLoggingEnabled(next)
        }
    }

    fun clearRecentDetections() {
        SnoreMonitorStateHolder.clearRecentDetections()
    }

    fun testAlertFeedback() {
        val cfg = uiState.value.config
        notifier.triggerSnoreAlert(
            consecutiveSnores = cfg.consecutiveSnoresRequired,
            windowSeconds = cfg.timeWindowSeconds,
        )
    }
}
