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
import com.blazify.music.eq.audio.CustomEqualizerAudioProcessor
import com.blazify.music.ui.theme.BlazeThemeColor
import com.blazify.music.utils.rememberPreference
import kotlin.math.cos
import kotlin.math.sin

/**
 * Poweramp-style dual Fidelity & SP Score (Signal Path) telemetry card,
 * live bit-depth / sample-rate chips, rotary Bass & Treble knobs,
 * Hi-Res / Limiter / Auto-EQ switches, quick Stereo/Reverb/Crossfeed pills,
 * and one-tap Clarity DSP presets.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AudioFidelityCard(
    songTitle: String?,
    report: AudioFidelityEngine.Report?,
    spReport: AudioFidelityEngine.SignalPathReport?,
    activePcm: CustomEqualizerAudioProcessor.ActivePcmFormat?,
    bandGains: List<Double>,
    preampDb: Double,
    eqEnabled: Boolean,
    toneBassDb: Double,
    toneTrebleDb: Double,
    limiterEnabled: Boolean,
    crossfeedEnabled: Boolean,
    powerampProcessing: Boolean = true,
    dspPrecisionLabel: String,
    outputModeLabel: String,
    bassBoost: Int,
    virtualizer: Int,
    reverbPreset: Int,
    loudnessBoostMb: Int = 0,
    onApplyClarity: (AudioFidelityEngine.ClarityProfile) -> Unit,
    onBassKnobChange: (Float) -> Unit,
    onTrebleKnobChange: (Float) -> Unit,
    onLimiterChange: (Boolean) -> Unit,
    onCrossfeedChange: (Boolean) -> Unit,
    onPowerampProcessingChange: (Boolean) -> Unit = {},
    onBassBoostToggle: (Int) -> Unit,
    onVirtualizerToggle: (Int) -> Unit,
    onReverbToggle: (Int) -> Unit,
    onLoudnessBoostToggle: (Int) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val (hiResEnabled, onHiResChange) = rememberPreference(HiResFloatOutputKey, true)
    val (autoEqDevice, onAutoEqDeviceChange) = rememberPreference(AutoEqByDeviceKey, false)

    val score = report?.score ?: 0
    val ringColor = when {
        report == null -> MaterialTheme.colorScheme.outlineVariant
        report.isLossless && score >= 90 -> Color(0xFF38BDF8)
        report.isLossless -> BlazeThemeColor
        score >= 66 -> MaterialTheme.colorScheme.primary
        score >= 48 -> Color(0xFFFBBF24)
        else -> MaterialTheme.colorScheme.error
    }
    val spScore = spReport?.spScore ?: 0
    val spRingColor = when {
        spReport == null -> MaterialTheme.colorScheme.outlineVariant
        spReport.clipRisk -> MaterialTheme.colorScheme.error
        spReport.bitPerfect || spScore >= 92 -> Color(0xFF38BDF8)
        spScore >= 80 -> BlazeThemeColor
        spScore >= 62 -> Color(0xFFFBBF24)
        else -> MaterialTheme.colorScheme.error
    }
    val clipRisk = spReport?.clipRisk
        ?: (!limiterEnabled && AudioFidelityEngine.isClipRisk(if (eqEnabled) bandGains else emptyList(), if (eqEnabled) preampDb else 0.0, toneBassDb, toneTrebleDb))

    val bassValue = toneBassDb.toFloat().coerceIn(-12f, 12f)
    val trebleValue = toneTrebleDb.toFloat().coerceIn(-12f, 12f)

    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                ScoreRing(
                    valueText = if (report != null) "$score" else "--",
                    label = "FIDELITY",
                    fraction = if (report != null) score.coerceIn(0, 100) / 100f else 0f,
                    ringColor = ringColor,
                )

                Spacer(Modifier.width(8.dp))

                ScoreRing(
                    valueText = if (spReport != null) "$spScore" else "--",
                    label = "SP SCORE",
                    fraction = if (spReport != null) spScore.coerceIn(0, 100) / 100f else 0f,
                    ringColor = spRingColor,
                )

                Spacer(Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = buildString {
                            append(report?.tier ?: "Ready")
                            spReport?.let { append(" • ${it.tier}") }
                        },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (clipRisk) MaterialTheme.colorScheme.error else ringColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = songTitle ?: "Play a track to inspect signal path",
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
                            activePcm?.let { pcm ->
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                ) {
                                    Text(
                                        text = "DSP ${pcm.sampleRateHz / 1000.0}k ${pcm.encodingName}",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            val pathLine = spReport?.pipelineStage ?: "$outputModeLabel • $dspPrecisionLabel"
            Text(
                text = pathLine,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            val statusLine = spReport?.bottleneckNote ?: run {
                val limStatus = if (limiterEnabled) "Limiter ON" else "Limiter OFF"
                val volTag = if (loudnessBoostMb > 0) " • Vol +${String.format("%.1f", loudnessBoostMb / 100f)} dB" else ""
                "$dspPrecisionLabel • $limStatus • Preamp ${String.format("%.1f", preampDb)} dB$volTag"
            }
            Spacer(Modifier.height(2.dp))
            Text(
                text = statusLine,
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

            // Quick Loudness / Stereo Width / Bass / Reverb / Crossfeed pills
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                QuickAudioChip(
                    label = if (loudnessBoostMb > 0) "Vol +${String.format("%.1f", loudnessBoostMb / 100f)} dB" else "Vol Boost",
                    active = loudnessBoostMb > 0,
                    onClick = { onLoudnessBoostToggle(if (loudnessBoostMb > 0) 0 else 600) },
                )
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
                    onClick = { onCrossfeedChange(!crossfeedEnabled) },
                )
            }

            Spacer(Modifier.height(12.dp))

            // Compact toggles for Poweramp DSP, Hi-Res 32-bit float, Preamp Limiter, Auto-EQ by Device
            CompactAudioSwitch("Poweramp Audio Processing", powerampProcessing, onPowerampProcessingChange)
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
                        virtualizer == profile.virtualizer &&
                        loudnessBoostMb == profile.loudnessBoostMb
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
private fun ScoreRing(
    valueText: String,
    label: String,
    fraction: Float,
    ringColor: Color,
) {
    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(62.dp)) {
        val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
        Canvas(modifier = Modifier.size(62.dp)) {
            drawArc(
                color = trackColor,
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                style = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Round),
            )
            drawArc(
                color = ringColor,
                startAngle = -90f,
                sweepAngle = 360f * fraction.coerceIn(0f, 1f),
                useCenter = false,
                style = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Round),
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = valueText,
                fontSize = 18.sp,
                fontWeight = FontWeight.ExtraBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = label,
                fontSize = 6.5.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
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
    val normalized = ((value + 12f) / 24f).coerceIn(0f, 1f)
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
                        current = (current - dragAmount.y * 0.08f).coerceIn(-12f, 12f)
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
