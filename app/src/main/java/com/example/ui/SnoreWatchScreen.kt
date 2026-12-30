package com.example.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.monitor.MonitorPhase
import com.example.monitor.MonitorUiState
import com.example.ui.components.AcousticRadarCard
import com.example.ui.components.AlertRulesCard
import com.example.ui.components.SoundsCatalogDialog
import com.example.ui.components.detectionLogItems

@Composable
fun SnoreWatchScreen(
    uiState: MonitorUiState,
    playingAudioPath: String?,
    exportMessage: String?,
    hasAudioPermission: Boolean,
    permanentlyDeniedAudio: Boolean,
    onStartMonitoringClick: () -> Unit,
    onStopMonitoringClick: () -> Unit,
    onRequestPermissionClick: () -> Unit,
    onOpenSettingsClick: () -> Unit,
    onNotificationsEnabledChanged: (Boolean) -> Unit,
    onConsecutiveSnoresChanged: (Int) -> Unit,
    onTimeWindowChanged: (Int) -> Unit,
    onMinSnoreConfidenceChanged: (Int) -> Unit,
    onMinSoundLevelChanged: (Int) -> Unit,
    onAlertVolumeChanged: (Int) -> Unit,
    onToggleLoggingClick: () -> Unit,
    onTogglePlayClip: (String) -> Unit,
    onExportLogClick: () -> Unit,
    onDismissExportMessage: () -> Unit,
    onClearLogClick: () -> Unit,
    onTestAlertClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showSoundsDialog by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(exportMessage) {
        if (!exportMessage.isNullOrBlank()) {
            snackbarHostState.showSnackbar(exportMessage)
            onDismissExportMessage()
        }
    }

    val bgBrush = Brush.verticalGradient(
        colors = listOf(
            MaterialTheme.colorScheme.background,
            MaterialTheme.colorScheme.surface,
            MaterialTheme.colorScheme.background,
        ),
    )

    if (showSoundsDialog) {
        SoundsCatalogDialog(onDismiss = { showSoundsDialog = false })
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .background(bgBrush),
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        contentWindowInsets = WindowInsets.safeDrawing,
    ) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(bgBrush)
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            val isExpanded = maxWidth >= 820.dp

            if (isExpanded) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 1080.dp)
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    TopObservatoryHeader(uiState = uiState)

                    AnimatedVisibility(visible = !hasAudioPermission) {
                        PermissionBanner(
                            permanentlyDenied = permanentlyDeniedAudio,
                            onRequestPermission = onRequestPermissionClick,
                            onOpenSettings = onOpenSettingsClick,
                        )
                    }

                    AnimatedVisibility(visible = !uiState.errorMessage.isNullOrBlank()) {
                        ErrorNoticeCard(message = uiState.errorMessage.orEmpty())
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(20.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            AcousticRadarCard(uiState = uiState)
                            MonitoringActionButton(
                                isMonitoring = uiState.isMonitoring,
                                isWakeLockHeld = uiState.isWakeLockHeld,
                                onStartClick = onStartMonitoringClick,
                                onStopClick = onStopMonitoringClick,
                            )
                            QuickUtilityRow(
                                notificationsEnabled = uiState.config.notificationsEnabled,
                                onSoundsClick = { showSoundsDialog = true },
                                onTestAlertClick = onTestAlertClick,
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                        }

                        LazyColumn(
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(bottom = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            item(key = "alert_rules") {
                                AlertRulesCard(
                                    config = uiState.config,
                                    onNotificationsEnabledChanged = onNotificationsEnabledChanged,
                                    onConsecutiveSnoresChanged = onConsecutiveSnoresChanged,
                                    onTimeWindowChanged = onTimeWindowChanged,
                                    onMinSnoreConfidenceChanged = onMinSnoreConfidenceChanged,
                                    onMinSoundLevelChanged = onMinSoundLevelChanged,
                                    onAlertVolumeChanged = onAlertVolumeChanged,
                                )
                            }
                            detectionLogItems(
                                detections = uiState.recentDetections,
                                isLoggingEnabled = uiState.isLoggingEnabled,
                                playingAudioPath = playingAudioPath,
                                lastAlertAudioPath = uiState.lastAlertAudioPath,
                                lastAlertAudioDurationSeconds = uiState.lastAlertAudioDurationSeconds,
                                onToggleLogging = onToggleLoggingClick,
                                onTogglePlayClip = onTogglePlayClip,
                                onExportLog = onExportLogClick,
                                onClearLog = onClearLogClick,
                            )
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 600.dp),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    item(key = "top_header") {
                        TopObservatoryHeader(uiState = uiState)
                    }

                    if (!hasAudioPermission) {
                        item(key = "permission_banner") {
                            PermissionBanner(
                                permanentlyDenied = permanentlyDeniedAudio,
                                onRequestPermission = onRequestPermissionClick,
                                onOpenSettings = onOpenSettingsClick,
                            )
                        }
                    }

                    if (!uiState.errorMessage.isNullOrBlank()) {
                        item(key = "error_banner") {
                            ErrorNoticeCard(message = uiState.errorMessage.orEmpty())
                        }
                    }

                    item(key = "acoustic_radar") {
                        AcousticRadarCard(uiState = uiState)
                    }

                    item(key = "monitoring_button") {
                        MonitoringActionButton(
                            isMonitoring = uiState.isMonitoring,
                            isWakeLockHeld = uiState.isWakeLockHeld,
                            onStartClick = onStartMonitoringClick,
                            onStopClick = onStopMonitoringClick,
                        )
                    }

                    item(key = "quick_utilities") {
                        QuickUtilityRow(
                            notificationsEnabled = uiState.config.notificationsEnabled,
                            onSoundsClick = { showSoundsDialog = true },
                            onTestAlertClick = onTestAlertClick,
                        )
                    }

                    item(key = "alert_rules") {
                        AlertRulesCard(
                            config = uiState.config,
                            onNotificationsEnabledChanged = onNotificationsEnabledChanged,
                            onConsecutiveSnoresChanged = onConsecutiveSnoresChanged,
                            onTimeWindowChanged = onTimeWindowChanged,
                            onMinSnoreConfidenceChanged = onMinSnoreConfidenceChanged,
                            onMinSoundLevelChanged = onMinSoundLevelChanged,
                            onAlertVolumeChanged = onAlertVolumeChanged,
                        )
                    }

                    detectionLogItems(
                        detections = uiState.recentDetections,
                        isLoggingEnabled = uiState.isLoggingEnabled,
                        playingAudioPath = playingAudioPath,
                        lastAlertAudioPath = uiState.lastAlertAudioPath,
                        lastAlertAudioDurationSeconds = uiState.lastAlertAudioDurationSeconds,
                        onToggleLogging = onToggleLoggingClick,
                        onTogglePlayClip = onTogglePlayClip,
                        onExportLog = onExportLogClick,
                        onClearLog = onClearLogClick,
                    )

                    item(key = "bottom_spacer") {
                        Spacer(modifier = Modifier.height(12.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickUtilityRow(
    notificationsEnabled: Boolean,
    onSoundsClick: () -> Unit,
    onTestAlertClick: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        FilledTonalButton(
            onClick = onSoundsClick,
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .testTag("sounds_button"),
            shape = MaterialTheme.shapes.medium,
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.FormatListBulleted,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.sounds_button),
                style = MaterialTheme.typography.labelLarge,
            )
        }

        OutlinedButton(
            onClick = onTestAlertClick,
            enabled = notificationsEnabled,
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .testTag("test_alert_button"),
            shape = MaterialTheme.shapes.medium,
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.NotificationsActive,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.test_alert_button),
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}

@Composable
private fun TopObservatoryHeader(uiState: MonitorUiState) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                modifier = Modifier.size(44.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Bedtime,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }

            Column {
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(R.string.tagline),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Column(
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            StatusPill(phase = uiState.phase, cooldownSeconds = uiState.cooldownRemainingSeconds)

            AnimatedVisibility(visible = uiState.isMonitoring && uiState.isWakeLockHeld) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    modifier = Modifier.testTag("wake_lock_badge"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Bolt,
                            contentDescription = stringResource(R.string.ic_wake_lock_desc),
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = stringResource(R.string.wake_lock_active),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusPill(
    phase: MonitorPhase,
    cooldownSeconds: Int,
) {
    val (label, dotColor, containerColor) = when (phase) {
        MonitorPhase.LISTENING -> Triple(
            stringResource(R.string.status_monitoring),
            MaterialTheme.colorScheme.primary,
            MaterialTheme.colorScheme.primaryContainer,
        )
        MonitorPhase.COOLDOWN -> Triple(
            "${stringResource(R.string.status_cooldown)} ${cooldownSeconds}s",
            MaterialTheme.colorScheme.secondary,
            MaterialTheme.colorScheme.secondaryContainer,
        )
        MonitorPhase.ERROR -> Triple(
            "Error",
            MaterialTheme.colorScheme.error,
            MaterialTheme.colorScheme.errorContainer,
        )
        MonitorPhase.IDLE -> Triple(
            stringResource(R.string.status_idle),
            MaterialTheme.colorScheme.onSurfaceVariant,
            MaterialTheme.colorScheme.surfaceContainerHigh,
        )
    }

    Surface(
        shape = RoundedCornerShape(50),
        color = containerColor,
        modifier = Modifier.testTag("monitor_status_pill"),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(dotColor),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun MonitoringActionButton(
    isMonitoring: Boolean,
    isWakeLockHeld: Boolean,
    onStartClick: () -> Unit,
    onStopClick: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Button(
            onClick = if (isMonitoring) onStopClick else onStartClick,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 58.dp)
                .testTag("start_monitoring_button"),
            shape = MaterialTheme.shapes.medium,
            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 16.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (isMonitoring) {
                    MaterialTheme.colorScheme.errorContainer
                } else {
                    MaterialTheme.colorScheme.primary
                },
                contentColor = if (isMonitoring) {
                    MaterialTheme.colorScheme.onErrorContainer
                } else {
                    MaterialTheme.colorScheme.onPrimary
                },
            ),
        ) {
            Icon(
                imageVector = if (isMonitoring) Icons.Rounded.Stop else Icons.Rounded.Mic,
                contentDescription = null,
                modifier = Modifier.size(22.dp),
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = if (isMonitoring) {
                    stringResource(R.string.stop_monitoring)
                } else {
                    stringResource(R.string.start_monitoring)
                },
                style = MaterialTheme.typography.titleMedium,
            )
        }

        if (isMonitoring) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Bolt,
                    contentDescription = null,
                    tint = if (isWakeLockHeld) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.wake_lock_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun PermissionBanner(
    permanentlyDenied: Boolean,
    onRequestPermission: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.secondaryContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.MicOff,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.size(22.dp),
            )
            Text(
                text = if (permanentlyDenied) {
                    stringResource(R.string.permission_settings_hint)
                } else {
                    stringResource(R.string.permission_mic_required)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = if (permanentlyDenied) onOpenSettings else onRequestPermission,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("grant_permission_button"),
            ) {
                Text(
                    text = if (permanentlyDenied) {
                        stringResource(R.string.open_settings)
                    } else {
                        stringResource(R.string.permission_grant_action)
                    },
                    color = MaterialTheme.colorScheme.secondary,
                )
            }
        }
    }
}

@Composable
private fun ErrorNoticeCard(message: String) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.errorContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.ErrorOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
        }
    }
}
