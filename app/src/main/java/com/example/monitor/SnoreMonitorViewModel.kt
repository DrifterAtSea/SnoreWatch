package com.example.monitor

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class SnoreMonitorViewModel(application: Application) : AndroidViewModel(application) {
    private val settingsRepository = MonitorSettingsRepository(application.applicationContext)
    private val logRepository = SnoreLogRepository(application.applicationContext)
    private val notifier = SnoreAlertNotifier(application.applicationContext)
    private val clipPlayer = SnoreClipPlayer()

    val uiState: StateFlow<MonitorUiState> = SnoreMonitorStateHolder.state
    val playingAudioPath: StateFlow<String?> = clipPlayer.playingAudioPath

    private val _exportMessage = MutableStateFlow<String?>(null)
    val exportMessage: StateFlow<String?> = _exportMessage.asStateFlow()

    init {
        notifier.ensureChannelsCreated()
        viewModelScope.launch(Dispatchers.IO) {
            val savedLog = logRepository.load()
            SnoreMonitorStateHolder.hydrateFromDiskIfNeeded(savedLog)
        }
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

    fun updateMinSnoreConfidencePercent(percent: Int) {
        val current = uiState.value.config
        val updated = current.copy(minSnoreConfidencePercent = percent).clamped()
        SnoreMonitorStateHolder.updateConfig(updated)
        viewModelScope.launch {
            settingsRepository.updateMinSnoreConfidencePercent(updated.minSnoreConfidencePercent)
        }
    }

    fun updateMinSoundLevelPercent(percent: Int) {
        val current = uiState.value.config
        val updated = current.copy(minSoundLevelPercent = percent).clamped()
        SnoreMonitorStateHolder.updateConfig(updated)
        viewModelScope.launch {
            settingsRepository.updateMinSoundLevelPercent(updated.minSoundLevelPercent)
        }
    }

    fun updateAlertVolumePercent(percent: Int) {
        val current = uiState.value.config
        val updated = current.copy(alertVolumePercent = percent).clamped()
        SnoreMonitorStateHolder.updateConfig(updated)
        SnoreAlertController.updateLiveVolumeIfPlaying(updated.alertVolumePercent)
        viewModelScope.launch {
            settingsRepository.updateAlertVolumePercent(updated.alertVolumePercent)
        }
    }

    fun updateNotificationsEnabled(enabled: Boolean) {
        val current = uiState.value.config
        val updated = current.copy(notificationsEnabled = enabled).clamped()
        SnoreMonitorStateHolder.updateConfig(updated)
        if (!enabled && SnoreAlertController.isAlertActive.value) {
            SnoreAlertController.stopAlert(getApplication(), notifyDismissed = true)
        }
        viewModelScope.launch {
            settingsRepository.updateNotificationsEnabled(enabled)
        }
    }

    fun toggleLoggingEnabled() {
        val next = !uiState.value.isLoggingEnabled
        SnoreMonitorStateHolder.setLoggingEnabled(next)
        viewModelScope.launch {
            settingsRepository.updateLoggingEnabled(next)
        }
    }

    fun togglePlayClip(filePath: String) {
        clipPlayer.togglePlay(filePath)
    }

    fun exportLogToCsv() {
        viewModelScope.launch(Dispatchers.IO) {
            val entries = uiState.value.recentDetections.ifEmpty {
                logRepository.load().detections
            }
            val result = SnoreLogCsvExporter.exportToDownloads(
                context = getApplication(),
                detections = entries,
            )
            _exportMessage.value = if (result.success) {
                val entryWord = if (result.entryCount == 1) "entry" else "entries"
                "Exported ${result.entryCount} $entryWord to ${result.destinationDescription}"
            } else {
                result.errorMessage ?: "Unable to export ${SnoreLogCsvExporter.EXPORT_FILE_NAME}"
            }
        }
    }

    fun clearExportMessage() {
        _exportMessage.value = null
    }

    fun clearRecentDetections() {
        clipPlayer.stop()
        val stateBeforeClear = uiState.value
        val referencedPaths = buildList {
            stateBeforeClear.recentDetections.mapNotNullTo(this) { it.audioFilePath }
            stateBeforeClear.lastAlertAudioPath?.let { add(it) }
        }
        SnoreMonitorStateHolder.clearRecentDetections()
        viewModelScope.launch(Dispatchers.IO) {
            logRepository.clearAll(referencedPaths)
        }
    }

    fun testAlertFeedback() {
        val cfg = uiState.value.config
        if (!cfg.notificationsEnabled) return
        notifier.triggerSnoreAlert(
            consecutiveSnores = cfg.consecutiveSnoresRequired,
            windowSeconds = cfg.timeWindowSeconds,
            alertVolumePercent = cfg.alertVolumePercent,
        )
    }

    override fun onCleared() {
        clipPlayer.release()
        super.onCleared()
    }
}
