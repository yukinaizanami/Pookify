package com.blazify.music.ui.screens.equalizer

import android.media.audiofx.PresetReverb
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.blazify.music.constants.AutoEqByDeviceKey
import com.blazify.music.constants.CrossfeedEnabledKey
import com.blazify.music.constants.HiResFloatOutputKey
import com.blazify.music.constants.PreampLimiterEnabledKey
import com.blazify.music.eq.AudioFidelityEngine
import com.blazify.music.ui.theme.BlazeThemeColor
import com.blazify.music.utils.rememberPreference
import kotlin.math.cos
import kotlin.math.sin

/**
 * Poweramp-style Fidelity Score, live bit-depth / sample-rate telemetry,
 * rotary Bass & Treble knobs, Hi-Res / Limiter / Auto-EQ switches,
 * quick Stereo/Reverb/Crossfeed controls, and one-tap Clarity DSP presets.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AudioFidelityCard(
    songTitle: String?,
    report: AudioFidelityEngine.Report?,
    bandGains: List<Double>,
    preampDb: Double,
    eqEnabled: Boolean,
    bassBoost: Int,
    virtualizer: Int,
    reverbPreset: Int,
    onApplyClarity: (AudioFidelityEngine.ClarityProfile) -> Unit,
    onBassKnobChange: (Float) -> Unit,
    onTrebleKnobChange: (Float) -> Unit,
    onBassBoostToggle: (Int) -> Unit,
    onVirtualizerToggle: (Int) -> Unit,
    onReverbToggle: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val (hiResEnabled, onHiResChange) = rememberPreference(HiResFloatOutputKey, true)
    val (limiterEnabled, onLimiterChange) = rememberPreference(PreampLimiterEnabledKey, true)
    val (autoEqDevice, onAutoEqDeviceChange) = rememberPreference(AutoEqByDeviceKey, false)
    val (crossfeedEnabled, onCrossfeedChange) = rememberPreference(CrossfeedEnabledKey, false)

    val score = report?.score ?: 0
    val ringColor = when {
        report == null -> MaterialTheme.colorScheme.outlineVariant
        report.isLossless && score >= 90 -> Color(0xFF38BDF8)
        report.isLossless -> BlazeThemeColor
        score >= 66 -> MaterialTheme.colorScheme.primary
        score >= 48 -> Color(0xFFFBBF24)
        else -> MaterialTheme.colorScheme.error
    }
    val clipRisk = eqEnabled && !limiterEnabled && AudioFidelityEngine.isClipRisk(bandGains, preampDb)

    val bassValue = ((bandGains.getOrElse(0) { 0.0 } + bandGains.getOrElse(1) { 0.0 }) / 2.0).toFloat().coerceIn(-10f, 10f)
    val trebleValue = ((bandGains.getOrElse(8) { 0.0 } + bandGains.getOrElse(9) { 0.0 }) / 2.0).toFloat().coerceIn(-10f, 10f)

    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.size(68.dp)) {
                    val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                    Canvas(modifier = Modifier.size(68.dp)) {
                        drawArc(
                            color = trackColor,
                            startAngle = -90f,
                            sweepAngle = 360f,
                            useCenter = false,
                            style = Stroke(width = 7.dp.toPx(), cap = StrokeCap.Round),
                        )
                        drawArc(
                            color = ringColor,
                            startAngle = -90f,
                            sweepAngle = 360f * (score.coerceIn(0, 100) / 100f),
                            useCenter = false,
                            style = Stroke(width = 7.dp.toPx(), cap = StrokeCap.Round),
                        )
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = if (report != null) "$score" else "--",
                            fontSize = 20.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "FIDELITY",
                            fontSize = 7.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Spacer(Modifier.width(14.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = report?.tier ?: "Play a track to inspect",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = ringColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = songTitle ?: "Sakura Hi-Res DSP engine ready",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (report != null) {
                        Spacer(Modifier.height(6.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            report.summaryChips.forEach { chip ->
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                ) {
                                    Text(
                                        text = chip,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            val dspMode = if (hiResEnabled) "32-bit Float Hi-Res" else "Standard 16-bit"
            val limStatus = if (limiterEnabled) "Limiter ON" else "Limiter OFF"
            val headroomText = if (clipRisk) {
                "Clip warning: boost exceeds preamp (${String.format("%.1f", preampDb)} dB)"
            } else {
                "$dspMode • $limStatus • Preamp ${String.format("%.1f", preampDb)} dB"
            }
            Text(
                text = headroomText,
                style = MaterialTheme.typography.labelSmall,
                color = if (clipRisk) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(Modifier.height(14.dp))

            // Poweramp-style rotary Bass & Treble knobs
            Row(
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                RotaryKnob(
                    label = "BASS",
                    value = bassValue,
                    onValueChange = onBassKnobChange,
                    accent = BlazeThemeColor,
                )
                RotaryKnob(
                    label = "TREBLE",
                    value = trebleValue,
                    onValueChange = onTrebleKnobChange,
                    accent = MaterialTheme.colorScheme.primary,
                )
            }

            Spacer(Modifier.height(12.dp))

            // Quick Reverb / Stereo Width / Crossfeed pills
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                QuickAudioChip(
                    label = if (virtualizer > 0) "Stereo ${virtualizer / 10}%" else "Stereo Width",
                    active = virtualizer > 0,
                    onClick = { onVirtualizerToggle(if (virtualizer > 0) 0 else 450) },
                )
                QuickAudioChip(
                    label = if (bassBoost > 0) "Sub ${bassBoost / 10}%" else "Sub Bass",
                    active = bassBoost > 0,
                    onClick = { onBassBoostToggle(if (bassBoost > 0) 0 else 400) },
                )
                QuickAudioChip(
                    label = if (reverbPreset != PresetReverb.PRESET_NONE.toInt()) "Reverb ON" else "Reverb",
                    active = reverbPreset != PresetReverb.PRESET_NONE.toInt(),
                    onClick = {
                        onReverbToggle(
                            if (reverbPreset == PresetReverb.PRESET_NONE.toInt()) {
                                PresetReverb.PRESET_MEDIUMROOM.toInt()
                            } else {
                                PresetReverb.PRESET_NONE.toInt()
                            },
                        )
                    },
                )
                QuickAudioChip(
                    label = if (crossfeedEnabled) "Crossfeed ON" else "Crossfeed",
                    active = crossfeedEnabled,
                    onClick = {
                        val next = !crossfeedEnabled
                        onCrossfeedChange(next)
                        onVirtualizerToggle(if (next) 280 else 0)
                    },
                )
            }

            Spacer(Modifier.height(12.dp))

            // Compact toggles for Hi-Res 32-bit float, Preamp Limiter, Auto-EQ by Device
            CompactAudioSwitch("32-bit Float / Hi-Res DSP", hiResEnabled, onHiResChange)
            CompactAudioSwitch("Preamp Anti-Clip Limiter", limiterEnabled, onLimiterChange)
            CompactAudioSwitch("Auto-EQ per Output Device", autoEqDevice, onAutoEqDeviceChange)

            Spacer(Modifier.height(10.dp))

            Text(
                text = "Clarity & Power Audio Presets",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(8.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            ) {
                AudioFidelityEngine.CLARITY_PROFILES.forEach { profile ->
                    val active = eqEnabled &&
                        kotlin.math.abs(preampDb - profile.preampDb) < 0.15 &&
                        bassBoost == profile.bassBoost &&
                        virtualizer == profile.virtualizer
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .border(
                                width = 1.dp,
                                color = if (active) MaterialTheme.colorScheme.primary else Color.Transparent,
                                shape = RoundedCornerShape(14.dp),
                            ).clickable { onApplyClarity(profile) },
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)) {
                            Text(
                                text = profile.label,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = profile.description,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RotaryKnob(
    label: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    accent: Color,
) {
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
    val normalized = ((value + 10f) / 20f).coerceIn(0f, 1f)
    val startAngle = 135f
    val sweepTotal = 270f
    val indicatorDeg = startAngle + normalized * sweepTotal

    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(84.dp)
                .pointerInput(value) {
                    detectTapGestures(onDoubleTap = { onValueChange(0f) })
                }.pointerInput(value) {
                    var current = value
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        current = (current - dragAmount.y * 0.08f).coerceIn(-10f, 10f)
                        onValueChange(current)
                    }
                },
        ) {
            Canvas(modifier = Modifier.size(76.dp)) {
                drawArc(
                    color = trackColor,
                    startAngle = startAngle,
                    sweepAngle = sweepTotal,
                    useCenter = false,
                    style = Stroke(width = 7.dp.toPx(), cap = StrokeCap.Round),
                )
                drawArc(
                    color = accent,
                    startAngle = startAngle,
                    sweepAngle = sweepTotal * normalized,
                    useCenter = false,
                    style = Stroke(width = 7.dp.toPx(), cap = StrokeCap.Round),
                )
                val rad = Math.toRadians(indicatorDeg.toDouble())
                val r = size.minDimension * 0.34f
                val cx = size.width / 2f
                val cy = size.height / 2f
                drawCircle(
                    color = accent,
                    radius = 4.dp.toPx(),
                    center = Offset(cx + (cos(rad) * r).toFloat(), cy + (sin(rad) * r).toFloat()),
                )
            }
            Text(
                text = String.format("%+.1f", value),
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        Text(
            text = "$label (dB)",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun QuickAudioChip(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .border(
                width = 1.dp,
                color = if (active) MaterialTheme.colorScheme.primary else Color.Transparent,
                shape = RoundedCornerShape(12.dp),
            ).clickable(onClick = onClick),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun CompactAudioSwitch(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
