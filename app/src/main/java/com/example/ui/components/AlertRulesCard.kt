package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.monitor.MonitorConfig
import com.example.monitor.SnoreMonitorDefaults
import kotlin.math.roundToInt

@Composable
fun AlertRulesCard(
    config: MonitorConfig,
    onNotificationsEnabledChanged: (Boolean) -> Unit,
    onConsecutiveSnoresChanged: (Int) -> Unit,
    onTimeWindowChanged: (Int) -> Unit,
    onMinSnoreConfidenceChanged: (Int) -> Unit,
    onMinSoundLevelChanged: (Int) -> Unit,
    onAlertVolumeChanged: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Tune,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp),
                )
                Text(
                    text = stringResource(R.string.alert_rules_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }

            // Toggle: Enable / Disable Alert Notifications (sound, vibration, full-screen alert, status bar notification)
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                color = if (config.notificationsEnabled) {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLow
                },
                border = BorderStroke(
                    width = 1.dp,
                    color = if (config.notificationsEnabled) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                    } else {
                        MaterialTheme.colorScheme.outlineVariant
                    },
                ),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        imageVector = if (config.notificationsEnabled) {
                            Icons.Rounded.NotificationsActive
                        } else {
                            Icons.Rounded.NotificationsOff
                        },
                        contentDescription = null,
                        tint = if (config.notificationsEnabled) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(22.dp),
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.notifications_toggle_title),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = stringResource(
                                if (config.notificationsEnabled) {
                                    R.string.notifications_enabled_subtitle
                                } else {
                                    R.string.notifications_disabled_subtitle
                                },
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = config.notificationsEnabled,
                        onCheckedChange = onNotificationsEnabledChanged,
                        modifier = Modifier
                            .testTag("notifications_enabled_switch")
                            .semantics {
                                contentDescription = "Toggle alert notifications on or off"
                            },
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Slider 1: Consecutive Snores (1 to 5, default 2)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Repeat,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = stringResource(R.string.consecutive_snores_label),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                    ) {
                        val unit = if (config.consecutiveSnoresRequired == 1) "snore" else "snores"
                        Text(
                            text = "${config.consecutiveSnoresRequired} $unit",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier
                                .padding(horizontal = 12.dp, vertical = 4.dp)
                                .testTag("consecutive_snores_value"),
                        )
                    }
                }

                Slider(
                    value = config.consecutiveSnoresRequired.toFloat(),
                    onValueChange = { onConsecutiveSnoresChanged(it.roundToInt()) },
                    valueRange = SnoreMonitorDefaults.MIN_CONSECUTIVE_SNORES.toFloat()..
                        SnoreMonitorDefaults.MAX_CONSECUTIVE_SNORES.toFloat(),
                    steps = SnoreMonitorDefaults.MAX_CONSECUTIVE_SNORES -
                        SnoreMonitorDefaults.MIN_CONSECUTIVE_SNORES - 1,
                    colors = SliderDefaults.colors(
                        thumbColor = MaterialTheme.colorScheme.secondary,
                        activeTrackColor = MaterialTheme.colorScheme.secondary,
                        inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("consecutive_snores_slider")
                        .semantics {
                            contentDescription = "Consecutive snores required slider, maximum 5"
                        },
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "${SnoreMonitorDefaults.MIN_CONSECUTIVE_SNORES}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "Max ${SnoreMonitorDefaults.MAX_CONSECUTIVE_SNORES}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Slider 2: Time Window in Seconds (1 to 30, default 10)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Timer,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = stringResource(R.string.time_window_label),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.primaryContainer,
                    ) {
                        Text(
                            text = "${config.timeWindowSeconds} sec",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier
                                .padding(horizontal = 12.dp, vertical = 4.dp)
                                .testTag("time_window_value"),
                        )
                    }
                }

                Slider(
                    value = config.timeWindowSeconds.toFloat(),
                    onValueChange = { onTimeWindowChanged(it.roundToInt()) },
                    valueRange = SnoreMonitorDefaults.MIN_TIME_WINDOW_SECONDS.toFloat()..
                        SnoreMonitorDefaults.MAX_TIME_WINDOW_SECONDS.toFloat(),
                    steps = SnoreMonitorDefaults.MAX_TIME_WINDOW_SECONDS -
                        SnoreMonitorDefaults.MIN_TIME_WINDOW_SECONDS - 1,
                    colors = SliderDefaults.colors(
                        thumbColor = MaterialTheme.colorScheme.primary,
                        activeTrackColor = MaterialTheme.colorScheme.primary,
                        inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("time_window_slider")
                        .semantics {
                            contentDescription = "Detection window slider in seconds, maximum 30"
                        },
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "${SnoreMonitorDefaults.MIN_TIME_WINDOW_SECONDS}s",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "Max ${SnoreMonitorDefaults.MAX_TIME_WINDOW_SECONDS}s",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Slider 3: Minimum Snore Confidence (70% to 100%, 1% increments, default 80%)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Verified,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = stringResource(R.string.snore_confidence_label),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                    ) {
                        Text(
                            text = "${config.minSnoreConfidencePercent}%",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier
                                .padding(horizontal = 12.dp, vertical = 4.dp)
                                .testTag("snore_confidence_value"),
                        )
                    }
                }

                Slider(
                    value = config.minSnoreConfidencePercent.toFloat(),
                    onValueChange = { raw ->
                        onMinSnoreConfidenceChanged(
                            raw.roundToInt().coerceIn(
                                SnoreMonitorDefaults.MIN_SNORE_CONFIDENCE_PERCENT,
                                SnoreMonitorDefaults.MAX_SNORE_CONFIDENCE_PERCENT,
                            ),
                        )
                    },
                    valueRange = SnoreMonitorDefaults.MIN_SNORE_CONFIDENCE_PERCENT.toFloat()..
                        SnoreMonitorDefaults.MAX_SNORE_CONFIDENCE_PERCENT.toFloat(),
                    steps = SnoreMonitorDefaults.MAX_SNORE_CONFIDENCE_PERCENT -
                        SnoreMonitorDefaults.MIN_SNORE_CONFIDENCE_PERCENT - 1,
                    colors = SliderDefaults.colors(
                        thumbColor = MaterialTheme.colorScheme.tertiary,
                        activeTrackColor = MaterialTheme.colorScheme.tertiary,
                        inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("snore_confidence_slider")
                        .semantics {
                            contentDescription = "Minimum snore confidence percentage slider, 70 to 100 percent in 1 percent increments"
                        },
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "${SnoreMonitorDefaults.MIN_SNORE_CONFIDENCE_PERCENT}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "Max ${SnoreMonitorDefaults.MAX_SNORE_CONFIDENCE_PERCENT}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Slider 4: Minimum Average Sound Level (1% to 100%, 1% increments, default 50%)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.GraphicEq,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = stringResource(R.string.sound_level_threshold_label),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.primaryContainer,
                    ) {
                        Text(
                            text = "${config.minSoundLevelPercent}%",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier
                                .padding(horizontal = 12.dp, vertical = 4.dp)
                                .testTag("sound_level_value"),
                        )
                    }
                }

                Slider(
                    value = config.minSoundLevelPercent.toFloat(),
                    onValueChange = { raw ->
                        onMinSoundLevelChanged(
                            raw.roundToInt().coerceIn(
                                SnoreMonitorDefaults.MIN_SOUND_LEVEL_PERCENT,
                                SnoreMonitorDefaults.MAX_SOUND_LEVEL_PERCENT,
                            ),
                        )
                    },
                    valueRange = SnoreMonitorDefaults.MIN_SOUND_LEVEL_PERCENT.toFloat()..
                        SnoreMonitorDefaults.MAX_SOUND_LEVEL_PERCENT.toFloat(),
                    steps = SnoreMonitorDefaults.MAX_SOUND_LEVEL_PERCENT -
                        SnoreMonitorDefaults.MIN_SOUND_LEVEL_PERCENT - 1,
                    colors = SliderDefaults.colors(
                        thumbColor = MaterialTheme.colorScheme.primary,
                        activeTrackColor = MaterialTheme.colorScheme.primary,
                        inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        activeTickColor = Color.Transparent,
                        inactiveTickColor = Color.Transparent,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("sound_level_slider")
                        .semantics {
                            contentDescription = "Minimum average sound level threshold slider, 1 to 100 percent in 1 percent increments"
                        },
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "${SnoreMonitorDefaults.MIN_SOUND_LEVEL_PERCENT}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "Max ${SnoreMonitorDefaults.MAX_SOUND_LEVEL_PERCENT}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Slider 5: App-Only Alert Volume (1 to 100 in steps of 1, never affects global device volumes)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = stringResource(R.string.alert_volume_label),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                    ) {
                        Text(
                            text = "${config.alertVolumePercent}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier
                                .padding(horizontal = 12.dp, vertical = 4.dp)
                                .testTag("alert_volume_value"),
                        )
                    }
                }

                Slider(
                    value = config.alertVolumePercent.toFloat(),
                    onValueChange = { raw ->
                        onAlertVolumeChanged(
                            raw.roundToInt().coerceIn(
                                SnoreMonitorDefaults.MIN_ALERT_VOLUME_PERCENT,
                                SnoreMonitorDefaults.MAX_ALERT_VOLUME_PERCENT,
                            ),
                        )
                    },
                    valueRange = SnoreMonitorDefaults.MIN_ALERT_VOLUME_PERCENT.toFloat()..
                        SnoreMonitorDefaults.MAX_ALERT_VOLUME_PERCENT.toFloat(),
                    steps = SnoreMonitorDefaults.MAX_ALERT_VOLUME_PERCENT -
                        SnoreMonitorDefaults.MIN_ALERT_VOLUME_PERCENT - 1,
                    colors = SliderDefaults.colors(
                        thumbColor = MaterialTheme.colorScheme.secondary,
                        activeTrackColor = MaterialTheme.colorScheme.secondary,
                        inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        activeTickColor = Color.Transparent,
                        inactiveTickColor = Color.Transparent,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("alert_volume_slider")
                        .semantics {
                            contentDescription = "App alert volume slider, 1 to 100 in steps of 1, app audio only"
                        },
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "${SnoreMonitorDefaults.MIN_ALERT_VOLUME_PERCENT} (Quietest)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "App only · ${SnoreMonitorDefaults.MAX_ALERT_VOLUME_PERCENT} (Loudest)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Active rule explanation pill
            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                val countText = if (config.consecutiveSnoresRequired == 1) {
                    "1 snore or breathing sound"
                } else {
                    "${config.consecutiveSnoresRequired} consecutive snore/breathing sounds"
                }
                val summaryText = if (config.notificationsEnabled) {
                    "Opens full-screen alert with looping sound (app volume ${config.alertVolumePercent}/100), looping vibration, and status bar notification after $countText (≥${config.minSnoreConfidencePercent}% confidence and ≥${config.minSoundLevelPercent}% average sound level) within ${config.timeWindowSeconds}s until Stop Alert is tapped, then pauses detection for 10s."
                } else {
                    "Alert notifications are disabled. Counting and logging of $countText (≥${config.minSnoreConfidencePercent}% confidence and ≥${config.minSoundLevelPercent}% average sound level) within ${config.timeWindowSeconds}s continue silently without alert sound, vibration, or notifications."
                }
                Text(
                    text = summaryText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(12.dp),
                )
            }
        }
    }
}
