package com.example.monitor

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.snoreSettingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "snorewatch_settings",
)

class MonitorSettingsRepository(private val context: Context) {
    private object Keys {
        val CONSECUTIVE_SNORES = intPreferencesKey("consecutive_snores_required")
        val TIME_WINDOW_SECONDS = intPreferencesKey("time_window_seconds")
        val MIN_SNORE_CONFIDENCE_PERCENT = intPreferencesKey("min_snore_confidence_percent")
        val MIN_SOUND_LEVEL_PERCENT = intPreferencesKey("min_sound_level_percent")
        val ALERT_VOLUME_PERCENT = intPreferencesKey("alert_volume_percent")
        val NOTIFICATIONS_ENABLED = booleanPreferencesKey("notifications_enabled")
        val LOGGING_ENABLED = booleanPreferencesKey("logging_enabled")
    }

    val configFlow: Flow<MonitorConfig> = context.snoreSettingsDataStore.data.map { prefs ->
        MonitorConfig(
            consecutiveSnoresRequired = prefs[Keys.CONSECUTIVE_SNORES]
                ?: SnoreMonitorDefaults.DEFAULT_CONSECUTIVE_SNORES,
            timeWindowSeconds = prefs[Keys.TIME_WINDOW_SECONDS]
                ?: SnoreMonitorDefaults.DEFAULT_TIME_WINDOW_SECONDS,
            minSnoreConfidencePercent = prefs[Keys.MIN_SNORE_CONFIDENCE_PERCENT]
                ?: SnoreMonitorDefaults.DEFAULT_SNORE_CONFIDENCE_PERCENT,
            minSoundLevelPercent = prefs[Keys.MIN_SOUND_LEVEL_PERCENT]
                ?: SnoreMonitorDefaults.DEFAULT_SOUND_LEVEL_PERCENT,
            alertVolumePercent = prefs[Keys.ALERT_VOLUME_PERCENT]
                ?: SnoreMonitorDefaults.DEFAULT_ALERT_VOLUME_PERCENT,
            notificationsEnabled = prefs[Keys.NOTIFICATIONS_ENABLED]
                ?: SnoreMonitorDefaults.DEFAULT_NOTIFICATIONS_ENABLED,
        ).clamped()
    }

    val loggingEnabledFlow: Flow<Boolean> = context.snoreSettingsDataStore.data.map { prefs ->
        prefs[Keys.LOGGING_ENABLED] ?: true
    }

    suspend fun updateConsecutiveSnores(count: Int) {
        val clamped = count.coerceIn(
            SnoreMonitorDefaults.MIN_CONSECUTIVE_SNORES,
            SnoreMonitorDefaults.MAX_CONSECUTIVE_SNORES,
        )
        context.snoreSettingsDataStore.edit { prefs ->
            prefs[Keys.CONSECUTIVE_SNORES] = clamped
        }
    }

    suspend fun updateTimeWindowSeconds(seconds: Int) {
        val clamped = seconds.coerceIn(
            SnoreMonitorDefaults.MIN_TIME_WINDOW_SECONDS,
            SnoreMonitorDefaults.MAX_TIME_WINDOW_SECONDS,
        )
        context.snoreSettingsDataStore.edit { prefs ->
            prefs[Keys.TIME_WINDOW_SECONDS] = clamped
        }
    }

    suspend fun updateMinSnoreConfidencePercent(percent: Int) {
        val clamped = percent.coerceIn(
            SnoreMonitorDefaults.MIN_SNORE_CONFIDENCE_PERCENT,
            SnoreMonitorDefaults.MAX_SNORE_CONFIDENCE_PERCENT,
        )
        context.snoreSettingsDataStore.edit { prefs ->
            prefs[Keys.MIN_SNORE_CONFIDENCE_PERCENT] = clamped
        }
    }

    suspend fun updateMinSoundLevelPercent(percent: Int) {
        val clamped = percent.coerceIn(
            SnoreMonitorDefaults.MIN_SOUND_LEVEL_PERCENT,
            SnoreMonitorDefaults.MAX_SOUND_LEVEL_PERCENT,
        )
        context.snoreSettingsDataStore.edit { prefs ->
            prefs[Keys.MIN_SOUND_LEVEL_PERCENT] = clamped
        }
    }

    suspend fun updateAlertVolumePercent(percent: Int) {
        val clamped = percent.coerceIn(
            SnoreMonitorDefaults.MIN_ALERT_VOLUME_PERCENT,
            SnoreMonitorDefaults.MAX_ALERT_VOLUME_PERCENT,
        )
        context.snoreSettingsDataStore.edit { prefs ->
            prefs[Keys.ALERT_VOLUME_PERCENT] = clamped
        }
    }

    suspend fun updateNotificationsEnabled(enabled: Boolean) {
        context.snoreSettingsDataStore.edit { prefs ->
            prefs[Keys.NOTIFICATIONS_ENABLED] = enabled
        }
    }

    suspend fun updateLoggingEnabled(enabled: Boolean) {
        context.snoreSettingsDataStore.edit { prefs ->
            prefs[Keys.LOGGING_ENABLED] = enabled
        }
    }
}
