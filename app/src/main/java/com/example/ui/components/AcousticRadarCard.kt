package com.example.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.QuestionMark
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.monitor.MonitorPhase
import com.example.monitor.MonitorUiState
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AcousticRadarCard(
    uiState: MonitorUiState,
    modifier: Modifier = Modifier,
) {
    val meetsConfidence = uiState.currentConfidence >= uiState.config.minSnoreConfidence
    val meetsSoundLevel = uiState.currentSoundLevelPercent >= uiState.config.minSoundLevelPercent
    val isValidSnoring = uiState.isMonitoring &&
        uiState.currentIsSnoring &&
        meetsConfidence &&
        meetsSoundLevel
    val isSubThresholdConfidence = uiState.isMonitoring &&
        uiState.currentIsSnoring &&
        !meetsConfidence
    val isSubThresholdSoundLevel = uiState.isMonitoring &&
        uiState.currentIsSnoring &&
        meetsConfidence &&
        !meetsSoundLevel
    val isCooldown = uiState.phase == MonitorPhase.COOLDOWN

    val accentColor by animateColorAsState(
        targetValue = when {
            isCooldown || isValidSnoring -> MaterialTheme.colorScheme.secondary
            uiState.isMonitoring -> MaterialTheme.colorScheme.primary
            else -> MaterialTheme.colorScheme.tertiary
        },
        animationSpec = tween(durationMillis = 300),
        label = "radar_accent_color",
    )

    val borderColor by animateColorAsState(
        targetValue = when {
            isCooldown || isValidSnoring -> MaterialTheme.colorScheme.secondary.copy(alpha = 0.65f)
            uiState.isMonitoring -> MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
            else -> MaterialTheme.colorScheme.outlineVariant
        },
        animationSpec = tween(durationMillis = 300),
        label = "radar_border_color",
    )

    val animatedLevel by animateFloatAsState(
        targetValue = if (uiState.isMonitoring) uiState.audioLevel else 0.08f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "audio_level",
    )

    val infiniteTransition = rememberInfiniteTransition(label = "radar_pulse")
    val pulseProgress by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "pulse_progress",
    )

    val previewPainter = if (LocalInspectionMode.current) {
        painterResource(R.drawable.img_nocturnal_backdrop_1798352536360)
    } else {
        null
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
        border = BorderStroke(1.dp, borderColor),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            // Atmospheric nocturnal aurora banner layered behind the live radar
            AsyncImage(
                model = R.drawable.img_nocturnal_backdrop_1798352536360,
                contentDescription = stringResource(R.string.backdrop_content_desc),
                placeholder = previewPainter,
                error = previewPainter,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(210.dp),
                alpha = if (uiState.isMonitoring) 0.42f else 0.25f,
            )

            // Smooth vertical scrim ensuring crisp contrast for typography
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(210.dp)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.35f),
                                MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.88f),
                                MaterialTheme.colorScheme.surfaceContainer,
                            ),
                        ),
                    ),
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = stringResource(R.string.live_classification_label),
                    style = MaterialTheme.typography.labelSmall,
                    color = accentColor,
                )

                Spacer(modifier = Modifier.height(14.dp))

                // Live concentric acoustic sonar emblem
                Box(
                    modifier = Modifier.size(126.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val center = Offset(size.width / 2f, size.height / 2f)
                        val maxRadius = size.minDimension / 2f

                        // Outer ambient ring
                        drawCircle(
                            color = accentColor.copy(alpha = 0.14f),
                            radius = maxRadius * 0.94f,
                            center = center,
                            style = Stroke(width = 1.5.dp.toPx()),
                        )

                        if (uiState.isMonitoring) {
                            // Expanding pulse ring 1
                            val r1 = maxRadius * (0.45f + pulseProgress * 0.52f)
                            val a1 = (1f - pulseProgress) * 0.55f
                            drawCircle(
                                color = accentColor.copy(alpha = a1),
                                radius = r1,
                                center = center,
                                style = Stroke(width = 2.dp.toPx()),
                            )

                            // Offset pulse ring 2
                            val phase2 = (pulseProgress + 0.5f) % 1f
                            val r2 = maxRadius * (0.45f + phase2 * 0.52f)
                            val a2 = (1f - phase2) * 0.4f
                            drawCircle(
                                color = accentColor.copy(alpha = a2),
                                radius = r2,
                                center = center,
                                style = Stroke(width = 1.5.dp.toPx()),
                            )
                        }

                        // Reactive energy core halo
                        val coreRadius = maxRadius * (0.40f + animatedLevel * 0.18f)
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    accentColor.copy(alpha = if (uiState.isMonitoring) 0.34f else 0.16f),
                                    Color.Transparent,
                                ),
                                center = center,
                                radius = coreRadius * 1.45f,
                            ),
                            radius = coreRadius * 1.45f,
                            center = center,
                        )

                        drawCircle(
                            color = accentColor.copy(alpha = 0.22f),
                            radius = maxRadius * 0.42f,
                            center = center,
                        )
                    }

                    Surface(
                        modifier = Modifier.size(62.dp),
                        shape = CircleShape,
                        color = accentColor.copy(alpha = 0.18f),
                        border = BorderStroke(1.5.dp, accentColor.copy(alpha = 0.7f)),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            val icon = when {
                                isCooldown -> Icons.Rounded.HourglassTop
                                isValidSnoring -> Icons.Rounded.NotificationsActive
                                uiState.isMonitoring && uiState.currentIsUnknown -> Icons.Rounded.QuestionMark
                                uiState.isMonitoring -> Icons.Rounded.GraphicEq
                                else -> Icons.Rounded.Hearing
                            }
                            Icon(
                                imageVector = icon,
                                contentDescription = stringResource(R.string.ic_mic_desc),
                                tint = accentColor,
                                modifier = Modifier.size(30.dp),
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Primary classification display
                val displayLabel = when {
                    !uiState.isMonitoring -> stringResource(R.string.ready_to_monitor)
                    uiState.currentClassification.isBlank() -> stringResource(R.string.status_monitoring) + "…"
                    else -> uiState.currentClassification
                }

                AnimatedContent(
                    targetState = displayLabel,
                    transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(140)) },
                    label = "classification_label",
                ) { label ->
                    Text(
                        text = label,
                        style = MaterialTheme.typography.headlineLarge,
                        color = if (isValidSnoring) {
                            MaterialTheme.colorScheme.secondary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("live_classification_text"),
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))

                if (!uiState.isMonitoring) {
                    Text(
                        text = stringResource(R.string.tap_start_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                } else {
                    // Confidence & secondary classifications row
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (!uiState.currentIsUnknown && uiState.currentConfidence > 0f) {
                            val pct = (uiState.currentConfidence * 100f).roundToInt()
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = accentColor.copy(alpha = 0.16f),
                            ) {
                                Text(
                                    text = "$pct% confidence",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = accentColor,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                        }
                        if (uiState.currentSoundLevelPercent > 0) {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            ) {
                                Text(
                                    text = "Level ${uiState.currentSoundLevelPercent}%",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (meetsSoundLevel) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier
                                        .padding(horizontal = 10.dp, vertical = 4.dp)
                                        .testTag("live_sound_level_text"),
                                )
                            }
                        }
                        if (isSubThresholdConfidence) {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                            ) {
                                Text(
                                    text = "Below ${uiState.config.minSnoreConfidencePercent}% confidence",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                        } else if (isSubThresholdSoundLevel) {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                            ) {
                                Text(
                                    text = "Below ${uiState.config.minSoundLevelPercent}% sound level",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                        }
                        uiState.secondaryDetections.forEach { (name, score) ->
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            ) {
                                Text(
                                    text = "$name ${(score * 100f).roundToInt()}%",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Live 28-bar acoustic waveform strip
                AcousticWaveformStrip(
                    samples = uiState.waveformHistory,
                    barColor = accentColor,
                    isActive = uiState.isMonitoring && !isCooldown,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(34.dp),
                )

                Spacer(modifier = Modifier.height(16.dp))

                // Consecutive snore progress tracker
                SnoreStreakIndicator(
                    currentStreak = uiState.consecutiveSnoreCount,
                    requiredSnores = uiState.config.consecutiveSnoresRequired,
                    windowSeconds = uiState.config.timeWindowSeconds,
                    accentColor = MaterialTheme.colorScheme.secondary,
                )

                // Post-alert 10-second cooldown banner
                AnimatedVisibility(visible = isCooldown) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 14.dp)
                            .clip(MaterialTheme.shapes.medium)
                            .background(MaterialTheme.colorScheme.secondaryContainer)
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                            .testTag("cooldown_banner"),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.HourglassTop,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(18.dp),
                            )
                            val cooldownPrefix = if (uiState.config.notificationsEnabled) {
                                stringResource(R.string.cooldown_banner_prefix)
                            } else {
                                stringResource(R.string.cooldown_silent_banner_prefix)
                            }
                            Text(
                                text = "$cooldownPrefix ${uiState.cooldownRemainingSeconds}s",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        LinearProgressIndicator(
                            progress = { uiState.cooldownProgress.coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(50)),
                            color = MaterialTheme.colorScheme.secondary,
                            trackColor = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.5f),
                            strokeCap = StrokeCap.Round,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AcousticWaveformStrip(
    samples: List<Float>,
    barColor: Color,
    isActive: Boolean,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val count = samples.size.coerceAtLeast(1)
        val gap = 4.dp.toPx()
        val barWidth = ((size.width - gap * (count - 1)) / count).coerceAtLeast(2.dp.toPx())
        val centerY = size.height / 2f

        samples.forEachIndexed { index, raw ->
            val amp = if (isActive) raw.coerceIn(0.08f, 1f) else 0.12f
            val barHeight = (size.height * amp).coerceAtLeast(4.dp.toPx())
            val left = index * (barWidth + gap)
            val top = centerY - barHeight / 2f
            val alpha = if (isActive) {
                0.30f + (index.toFloat() / count) * 0.70f
            } else {
                0.22f
            }
            drawRoundRect(
                color = barColor.copy(alpha = alpha),
                topLeft = Offset(left, top),
                size = Size(barWidth, barHeight),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f),
            )
        }
    }
}

@Composable
private fun SnoreStreakIndicator(
    currentStreak: Int,
    requiredSnores: Int,
    windowSeconds: Int,
    accentColor: Color,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.snore_streak_label),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "Within ${windowSeconds}s window",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                repeat(requiredSnores) { index ->
                    val filled = index < currentStreak
                    Box(
                        modifier = Modifier
                            .size(12.dp)
                            .clip(CircleShape)
                            .background(
                                if (filled) accentColor else MaterialTheme.colorScheme.surfaceContainerHighest,
                            ),
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "$currentStreak/$requiredSnores",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (currentStreak > 0) accentColor else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
