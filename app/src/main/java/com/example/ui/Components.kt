package com.example.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AirplanemodeActive
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.engine.dsp.AudioEngineState
import com.example.engine.dsp.PersianVoices
import com.example.engine.dsp.PlaybackState
import com.example.engine.dsp.VoiceProfile
import com.example.ui.theme.OfflineGreenDark
import com.example.ui.theme.OfflineGreenLight
import java.util.Locale

@Composable
fun AvazHeroHeader(
    playbackState: PlaybackState,
    modifier: Modifier = Modifier
) {
    val isDark = isSystemInDarkTheme()
    val offlineColor = if (isDark) OfflineGreenDark else OfflineGreenLight
    val statusColor by animateColorAsState(
        targetValue = when (playbackState) {
            PlaybackState.SPEAKING -> MaterialTheme.colorScheme.secondary
            PlaybackState.PREPARING, PlaybackState.SYNTHESIZING -> MaterialTheme.colorScheme.tertiary
            PlaybackState.ERROR -> MaterialTheme.colorScheme.error
            else -> offlineColor
        },
        label = "statusColor"
    )
    val statusText = when (playbackState) {
        PlaybackState.IDLE -> stringResource(R.string.status_ready)
        PlaybackState.PREPARING -> stringResource(R.string.status_preparing)
        PlaybackState.SYNTHESIZING -> stringResource(R.string.status_synthesizing)
        PlaybackState.SPEAKING -> stringResource(R.string.status_speaking)
        PlaybackState.STOPPED -> stringResource(R.string.status_stopped)
        PlaybackState.ERROR -> stringResource(R.string.status_error)
    }

    val previewPainter = if (LocalInspectionMode.current) {
        painterResource(R.drawable.img_studio_banner_1798742204310)
    } else null

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        tonalElevation = 1.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f))
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(104.dp)
        ) {
            AsyncImage(
                model = R.drawable.img_studio_banner_1798742204310,
                contentDescription = stringResource(R.string.cd_hero_banner),
                placeholder = previewPainter,
                error = previewPainter,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(if (isDark) 0.16f else 0.52f)
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(
                                MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.94f),
                                MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.60f),
                                MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.88f)
                            )
                        )
                    )
            )
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = stringResource(R.string.app_name_persian),
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.padding(bottom = 2.dp)
                        )
                    }
                    Text(
                        text = stringResource(R.string.tts_engine_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = offlineColor.copy(alpha = 0.13f),
                        border = BorderStroke(1.dp, offlineColor.copy(alpha = 0.35f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Verified,
                                contentDescription = null,
                                tint = offlineColor,
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = stringResource(R.string.badge_offline),
                                style = MaterialTheme.typography.labelSmall,
                                color = offlineColor,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(statusColor)
                        )
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.labelMedium,
                            color = statusColor
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun LiveWaveformVisualizer(
    audioState: AudioEngineState,
    sampleRate: Int,
    phonemeCount: Int,
    modifier: Modifier = Modifier
) {
    val isActive = audioState.playbackState == PlaybackState.SPEAKING ||
        audioState.playbackState == PlaybackState.SYNTHESIZING ||
        audioState.playbackState == PlaybackState.PREPARING

    val idlePulse = rememberInfiniteTransition(label = "idlePulse")
    val shimmer by idlePulse.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(2200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "shimmer"
    )

    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val tertiaryColor = MaterialTheme.colorScheme.tertiary
    val baselineColor = MaterialTheme.colorScheme.outlineVariant
    val wfDesc = stringResource(R.string.cd_waveform)

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            width = 1.dp,
            color = if (isActive) secondaryColor.copy(alpha = 0.5f)
            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .semantics { contentDescription = wfDesc }
            ) {
                val count = audioState.waveformBars.size
                val slotWidth = size.width / count
                val barWidth = (slotWidth * 0.56f).coerceAtLeast(3.dp.toPx())
                val centerY = size.height / 2f

                drawLine(
                    color = baselineColor.copy(alpha = 0.45f),
                    start = Offset(0f, centerY),
                    end = Offset(size.width, centerY),
                    strokeWidth = 1.dp.toPx()
                )

                for (i in 0 until count) {
                    val normPos = i.toFloat() / (count - 1).coerceAtLeast(1)
                    val envelope = if (isActive) {
                        audioState.waveformBars[i].coerceIn(0.06f, 1f)
                    } else {
                        // Gentle calm Persian acoustic standing-wave preview when idle
                        val wave = kotlin.math.sin(normPos * Math.PI * 3.0 + shimmer * 1.4).toFloat()
                        0.08f + kotlin.math.abs(wave) * 0.14f
                    }
                    val barHeight = (envelope * size.height * 0.88f).coerceAtLeast(4.dp.toPx())
                    val x = i * slotWidth + (slotWidth - barWidth) / 2f
                    val y = centerY - barHeight / 2f

                    val barColor = when {
                        !isActive -> primaryColor.copy(alpha = 0.25f + 0.18f * envelope)
                        envelope > 0.65f -> tertiaryColor
                        normPos < 0.5f -> primaryColor
                        else -> secondaryColor
                    }

                    drawRoundRect(
                        color = barColor,
                        topLeft = Offset(x, y),
                        size = Size(barWidth, barHeight),
                        cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
                    )
                }
            }

            // Monospace live latency telemetry strip
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TelemetryChip(
                    label = "TTFA",
                    value = if (audioState.metrics.ttfaMs > 0L) "${audioState.metrics.ttfaMs}ms" else "<15ms",
                    accent = if (isActive || audioState.metrics.ttfaMs in 1..40) tertiaryColor else primaryColor,
                    modifier = Modifier.weight(1f)
                )
                TelemetryChip(
                    label = "RTF",
                    value = if (audioState.metrics.realTimeFactor > 0f) {
                        String.format(Locale.US, "%.2fx", audioState.metrics.realTimeFactor)
                    } else "LOCAL",
                    accent = secondaryColor,
                    modifier = Modifier.weight(1f)
                )
                TelemetryChip(
                    label = "RATE",
                    value = "${sampleRate / 1000f}k",
                    accent = primaryColor,
                    modifier = Modifier.weight(1f)
                )
                TelemetryChip(
                    label = "PHON",
                    value = "$phonemeCount",
                    accent = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun TelemetryChip(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = value,
                style = MaterialTheme.typography.labelMedium,
                color = accent,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
        }
    }
}

@Composable
fun VoiceSelectorRow(
    selectedVoice: VoiceProfile,
    onSelectVoice: (VoiceProfile) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(horizontal = 2.dp)
    ) {
        items(PersianVoices.ALL, key = { it.id }) { voice ->
            val selected = voice.id == selectedVoice.id
            Surface(
                modifier = Modifier
                    .height(48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { onSelectVoice(voice) }
                    .testTag("voice_chip_${voice.id}"),
                shape = RoundedCornerShape(14.dp),
                color = if (selected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.surfaceContainerLowest,
                border = BorderStroke(
                    width = 1.dp,
                    color = if (selected) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.outlineVariant
                )
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = null,
                        tint = if (selected) MaterialTheme.colorScheme.onPrimary
                        else MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = voice.nameFa,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (selected) MaterialTheme.colorScheme.onPrimary
                        else MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = voice.nameEn.substringBefore(' '),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (selected) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.8f)
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
fun OfflineBadgePill(modifier: Modifier = Modifier) {
    val isDark = isSystemInDarkTheme()
    val green = if (isDark) OfflineGreenDark else OfflineGreenLight
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(999.dp),
        color = green.copy(alpha = 0.12f)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.AirplanemodeActive,
                contentDescription = null,
                tint = green,
                modifier = Modifier.size(13.dp)
            )
            Text(
                text = stringResource(R.string.badge_zero_net),
                style = MaterialTheme.typography.labelSmall,
                color = green
            )
        }
    }
}
