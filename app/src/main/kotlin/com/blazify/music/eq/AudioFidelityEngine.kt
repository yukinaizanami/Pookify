package com.blazify.music.eq

import com.blazify.music.db.entities.FormatEntity
import com.blazify.music.eq.audio.CustomEqualizerAudioProcessor
import com.blazify.music.utils.LosslessAudioInfo
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Evaluates the playback stream / local file and live audio pipeline to compute:
 * 1) Fidelity Score (0-100): genuine source container/stream quality (never inflated by upsampling)
 * 2) SP Score (0-100): live Signal Path & DSP integrity (DSP precision, clipping headroom,
 *    sample-rate clock match, and hardware output route)
 */
object AudioFidelityEngine {
    data class Report(
        val score: Int,
        val tier: String,
        val codec: String,
        val isLossless: Boolean,
        val bitDepth: Int?,
        val sampleRateHz: Int?,
        val bitrateKbps: Int?,
        val channels: Int?,
        val loudnessDb: Double?,
    ) {
        val sampleRateLabel: String?
            get() = sampleRateHz?.takeIf { it > 0 }?.let { hz ->
                val khz = hz / 1000.0
                if (khz % 1.0 == 0.0) "${khz.toInt()} kHz" else String.format("%.1f kHz", khz)
            }

        val bitDepthLabel: String?
            get() = bitDepth?.takeIf { it > 0 }?.let { "$it-bit" }

        val bitrateLabel: String?
            get() = bitrateKbps?.takeIf { it > 0 }?.let { "$it kbps" }

        val channelLabel: String?
            get() = when (channels) {
                1 -> "Mono"
                2 -> "Stereo"
                in 3..32 -> "${channels}ch"
                else -> null
            }

        val summaryChips: List<String>
            get() = buildList {
                add(codec)
                bitDepthLabel?.let(::add)
                sampleRateLabel?.let(::add)
                bitrateLabel?.let(::add)
                channelLabel?.let(::add)
            }
    }

    /** One-tap Poweramp-style DSP clarity tuning presets applied to the 10-band biquad EQ + effects. */
    data class ClarityProfile(
        val id: String,
        val label: String,
        val description: String,
        val gains: List<Double>,
        val preampDb: Double,
        val bassBoost: Int,
        val virtualizer: Int,
        val loudnessBoostMb: Int = 0,
    )

    val CLARITY_PROFILES = listOf(
        ClarityProfile(
            id = "poweramp",
            label = "Poweramp",
            description = "Signature punch, crisp highs & studio loudness",
            gains = listOf(3.0, 2.5, 0.5, -0.5, 0.0, 1.0, 2.0, 3.0, 3.0, 2.5),
            preampDb = 3.5,
            bassBoost = 380,
            virtualizer = 220,
            loudnessBoostMb = 600,
        ),
        ClarityProfile(
            id = "clarity",
            label = "Clarity",
            description = "Crisp vocals, airy highs, clean low-mids",
            gains = listOf(0.5, 0.0, -1.0, -1.5, 0.5, 1.5, 2.5, 3.0, 2.5, 2.0),
            preampDb = 1.5,
            bassBoost = 0,
            virtualizer = 220,
            loudnessBoostMb = 300,
        ),
        ClarityProfile(
            id = "hifi",
            label = "Hi-Fi",
            description = "Balanced studio curve with gentle stereo width",
            gains = listOf(1.5, 1.0, 0.0, -0.5, 0.0, 0.5, 1.0, 1.8, 2.0, 1.5),
            preampDb = 2.0,
            bassBoost = 120,
            virtualizer = 160,
            loudnessBoostMb = 250,
        ),
        ClarityProfile(
            id = "punch",
            label = "Punch",
            description = "Tight sub-bass kick with sparkling detail",
            gains = listOf(3.5, 3.0, 1.0, -1.0, -0.5, 0.5, 1.5, 2.5, 2.5, 2.0),
            preampDb = 2.5,
            bassBoost = 350,
            virtualizer = 120,
            loudnessBoostMb = 450,
        ),
        ClarityProfile(
            id = "reference",
            label = "Bit-Exact",
            description = "Flat 0 dB reference path with effects bypassed",
            gains = List(10) { 0.0 },
            preampDb = 0.0,
            bassBoost = 0,
            virtualizer = 0,
            loudnessBoostMb = 0,
        ),
    )

    data class SignalPathReport(
        val spScore: Int,
        val tier: String,
        val pipelineStage: String,
        val bottleneckNote: String?,
        val clipRisk: Boolean,
        val bitPerfect: Boolean,
        val dspFloatMode: Boolean,
    )

    fun fromLocal(
        spec: LosslessAudioInfo.Spec,
        livePcm: CustomEqualizerAudioProcessor.ActivePcmFormat? = null,
    ): Report {
        val lossless = LosslessAudioInfo.isLossless(spec.codec, spec.codec)
        val decodedIntBits = livePcm?.takeIf { !it.isFloat && it.bitDepth >= 16 }?.bitDepth
        val bits = spec.bitDepth ?: decodedIntBits ?: if (lossless) 16 else null
        val sr = spec.sampleRateHz ?: livePcm?.sampleRateHz ?: 44100
        val channels = spec.channels ?: livePcm?.channelCount
        val score = computeScore(
            codec = spec.codec,
            isLossless = lossless,
            bitDepth = bits,
            sampleRateHz = sr,
            bitrateKbps = spec.bitrateKbps,
        )
        return Report(
            score = score,
            tier = tierFor(score, lossless),
            codec = spec.codec,
            isLossless = lossless,
            bitDepth = bits,
            sampleRateHz = sr,
            bitrateKbps = spec.bitrateKbps,
            channels = channels,
            loudnessDb = null,
        )
    }

    fun fromFormat(
        format: FormatEntity,
        livePcm: CustomEqualizerAudioProcessor.ActivePcmFormat? = null,
    ): Report {
        val rawMime = format.mimeType.lowercase()
        val rawCodec = format.codecs.lowercase()
        val codec = when {
            rawMime.contains("flac") || rawCodec.contains("flac") -> "FLAC"
            rawMime.contains("alac") || rawCodec.contains("alac") -> "ALAC"
            rawMime.contains("wav") || rawCodec.contains("pcm") -> "WAV/PCM"
            rawCodec.contains("opus") || rawMime.contains("webm") -> "OPUS"
            rawCodec.contains("mp4a") || rawMime.contains("mp4") || rawMime.contains("aac") -> "AAC"
            rawMime.contains("mpeg") || rawCodec.contains("mp3") -> "MP3"
            else -> format.codecs.substringBefore(".").uppercase().ifBlank { "AUDIO" }
        }
        val lossless = LosslessAudioInfo.isLossless(rawMime, codec)
        val bitrateKbps = if (format.bitrate > 0) (format.bitrate / 1000.0).roundToInt() else null
        val sr = format.sampleRate?.takeIf { it > 0 } ?: livePcm?.sampleRateHz
        val channels = livePcm?.channelCount ?: 2
        val inferredBitsFromBitrate = if (lossless && format.bitrate > 0 && sr != null && sr > 0) {
            val bps = format.bitrate.toDouble() / (sr.toDouble() * channels.coerceAtLeast(1).toDouble())
            if (bps > 16.5) 24 else null
        } else {
            null
        }
        val decodedIntBits = livePcm?.takeIf { !it.isFloat && it.bitDepth >= 16 }?.bitDepth
        val bits = if (lossless) decodedIntBits ?: inferredBitsFromBitrate ?: 16 else null
        val score = computeScore(
            codec = codec,
            isLossless = lossless,
            bitDepth = bits,
            sampleRateHz = sr,
            bitrateKbps = bitrateKbps,
        )
        return Report(
            score = score,
            tier = tierFor(score, lossless),
            codec = codec,
            isLossless = lossless,
            bitDepth = bits,
            sampleRateHz = sr,
            bitrateKbps = bitrateKbps,
            channels = channels,
            loudnessDb = format.loudnessDb,
        )
    }

    fun isClipRisk(
        bandGains: List<Double>,
        preampDb: Double,
        toneBassDb: Double = 0.0,
        toneTrebleDb: Double = 0.0,
    ): Boolean {
        val peakEqBoost = bandGains.maxOrNull()?.coerceAtLeast(0.0) ?: 0.0
        val peakToneBoost = max(toneBassDb.coerceAtLeast(0.0), toneTrebleDb.coerceAtLeast(0.0))
        return peakEqBoost + peakToneBoost + preampDb > 0.5
    }

    fun evaluateSignalPath(
        source: Report?,
        device: AudioOutputEngine.OutputDeviceReport?,
        outputMode: AudioOutputEngine.OutputMode,
        dspPrecision: AudioOutputEngine.DspPrecision,
        targetSampleRateHz: Int,
        targetBitDepth: Int,
        usbBitPerfectBypass: Boolean,
        hiResFloatPref: Boolean,
        eqEnabled: Boolean,
        bandGains: List<Double>,
        preampDb: Double,
        toneBassDb: Double,
        toneTrebleDb: Double,
        stereoWidth: Double,
        stereoBalance: Double,
        crossfeedEnabled: Boolean,
        limiterEnabled: Boolean,
    ): SignalPathReport {
        val floatOutput = AudioOutputEngine.shouldEnableFloatOutput(outputMode, targetBitDepth, hiResFloatPref)
        val hasEqBoost = eqEnabled && bandGains.any { abs(it) > 0.05 }
        val hasAnyDspProcessing = hasEqBoost ||
            abs(toneBassDb) > 0.05 ||
            abs(toneTrebleDb) > 0.05 ||
            crossfeedEnabled ||
            abs(stereoWidth - 1.0) > 0.01 ||
            abs(stereoBalance) > 0.01 ||
            (eqEnabled && abs(preampDb) > 0.05)

        val bitExact = usbBitPerfectBypass && !hasAnyDspProcessing && floatOutput
        val clipRisk = !bitExact && isClipRisk(
            bandGains = if (eqEnabled) bandGains else emptyList(),
            preampDb = if (eqEnabled) preampDb else 0.0,
            toneBassDb = toneBassDb,
            toneTrebleDb = toneTrebleDb,
        ) && !limiterEnabled

        val isHiResSource = (source?.bitDepth ?: 16) >= 24 || (source?.sampleRateHz ?: 44100) > 48_000
        val notes = mutableListOf<String>()

        // 1. Arithmetic precision / bypass integrity (max 35)
        val precisionScore = when {
            bitExact -> 35
            !floatOutput || targetBitDepth == 16 -> {
                if (isHiResSource) {
                    notes += "16-bit output downquantizes Hi-Res source"
                    12
                } else {
                    notes += "16-bit integer DSP limits dynamic headroom"
                    18
                }
            }
            dspPrecision == AudioOutputEngine.DspPrecision.FLOAT64 -> 35
            else -> 30
        }

        // 2. Output stage & physical route (max 30)
        val isBluetooth = device?.deviceTypeLabel?.contains("Bluetooth", ignoreCase = true) == true
        val isWired = device?.deviceTypeLabel?.contains("Wired", ignoreCase = true) == true
        val isUsbDac = device?.isUsbDac == true
        val routeScore = when {
            isUsbDac && (device.bitPerfectActive || outputMode == AudioOutputEngine.OutputMode.USB_DAC_DIRECT || usbBitPerfectBypass) -> 30
            isUsbDac || (isWired && floatOutput) -> 26
            isBluetooth -> {
                notes += "Bluetooth A2DP re-encodes audio wirelessly"
                15
            }
            floatOutput -> 20
            else -> 14
        }

        // 3. Clock & sample-rate matching (max 20)
        val srcRate = source?.sampleRateHz ?: 44_100
        val rateScore = if (targetSampleRateHz == 0 || targetSampleRateHz == srcRate) {
            val maxDeviceRate = device?.supportedSampleRates?.maxOrNull() ?: 0
            if (maxDeviceRate > 0 && srcRate > maxDeviceRate) {
                notes += "Hardware caps at ${AudioOutputEngine.formatSampleRateLabel(maxDeviceRate)}"
                12
            } else {
                20
            }
        } else {
            val high = max(srcRate, targetSampleRateHz)
            val low = min(srcRate, targetSampleRateHz).coerceAtLeast(1)
            if (high % low == 0) {
                14
            } else {
                notes += "Fixed ${AudioOutputEngine.formatSampleRateLabel(targetSampleRateHz)} forces async resampling"
                8
            }
        }

        // 4. Headroom & anti-clip safety (max 15; real penalty -20 if clipping)
        val headroomScore = when {
            clipRisk -> {
                notes.add(0, "Clipping risk: EQ/tone boost exceeds headroom with Limiter OFF")
                -20
            }
            bitExact -> 15
            else -> {
                val netGain = (if (eqEnabled) (bandGains.maxOrNull()?.coerceAtLeast(0.0) ?: 0.0) + preampDb else 0.0) +
                    max(toneBassDb.coerceAtLeast(0.0), toneTrebleDb.coerceAtLeast(0.0))
                if (netGain <= 0.5) 15 else 12
            }
        }

        val spScore = (precisionScore + routeScore + rateScore + headroomScore).coerceIn(0, 100)
        val spTier = when {
            clipRisk -> "Clip Risk"
            bitExact && isUsbDac -> "Bit-Perfect USB"
            spScore >= 92 -> "Studio Signal Path"
            spScore >= 80 -> "Hi-Res Clean"
            spScore >= 62 -> "Standard Path"
            else -> "Bottleneck"
        }

        val dspStage = when {
            bitExact -> "Bit-Exact Bypass"
            !floatOutput -> "16-bit PCM"
            dspPrecision == AudioOutputEngine.DspPrecision.FLOAT64 -> "64-bit DSP"
            else -> "32-bit Float DSP"
        }
        val destStage = device?.deviceName?.ifBlank { device.deviceTypeLabel } ?: outputMode.label
        val srcLabel = source?.let {
            val bd = it.bitDepthLabel ?: it.bitrateLabel ?: it.codec
            val sr = it.sampleRateLabel ?: ""
            listOf(it.codec, bd, sr).distinct().filter(String::isNotBlank).joinToString(" ")
        } ?: "No Track"

        return SignalPathReport(
            spScore = spScore,
            tier = spTier,
            pipelineStage = "$srcLabel -> $dspStage -> $destStage",
            bottleneckNote = notes.firstOrNull(),
            clipRisk = clipRisk,
            bitPerfect = bitExact,
            dspFloatMode = floatOutput,
        )
    }

    private fun computeScore(
        codec: String,
        isLossless: Boolean,
        bitDepth: Int?,
        sampleRateHz: Int?,
        bitrateKbps: Int?,
    ): Int {
        if (isLossless) {
            var s = 82
            val bits = bitDepth ?: 16
            val sr = sampleRateHz ?: 44100
            if (bits >= 24) s += 9
            if (bits >= 32) s += 2
            when {
                sr >= 176_400 -> s += 9
                sr >= 88_200 -> s += 7
                sr >= 48_000 -> s += 2
            }
            return s.coerceIn(78, 100)
        }
        val kbps = bitrateKbps ?: 128
        val opusBonus = if (codec == "OPUS") 10 else 0
        val raw = when {
            kbps >= 300 -> 76
            kbps >= 240 -> 71
            kbps >= 160 -> 63
            kbps >= 120 -> 56
            kbps >= 96 -> 46
            else -> 36
        } + opusBonus
        return raw.coerceIn(20, 77)
    }

    private fun tierFor(score: Int, isLossless: Boolean): String = when {
        isLossless && score >= 95 -> "Studio Master"
        isLossless && score >= 86 -> "Hi-Res Lossless"
        isLossless -> "CD Lossless"
        score >= 66 -> "High Quality"
        score >= 48 -> "Standard"
        else -> "Data Saver"
    }
}
