package com.blazify.music.eq

import com.blazify.music.db.entities.FormatEntity
import com.blazify.music.utils.LosslessAudioInfo
import kotlin.math.roundToInt

/**
 * Evaluates the playback stream or local file and computes a Poweramp-style
 * Fidelity Score (0-100), signal-path telemetry, and anti-clip headroom status.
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
    )

    val CLARITY_PROFILES = listOf(
        ClarityProfile(
            id = "clarity",
            label = "Clarity",
            description = "Crisp vocals, airy highs, clean low-mids",
            gains = listOf(0.5, 0.0, -1.0, -1.5, 0.5, 1.5, 2.5, 3.0, 2.5, 2.0),
            preampDb = -3.0,
            bassBoost = 0,
            virtualizer = 220,
        ),
        ClarityProfile(
            id = "hifi",
            label = "Hi-Fi",
            description = "Balanced studio curve with gentle stereo width",
            gains = listOf(1.5, 1.0, 0.0, -0.5, 0.0, 0.5, 1.0, 1.8, 2.0, 1.5),
            preampDb = -2.5,
            bassBoost = 120,
            virtualizer = 160,
        ),
        ClarityProfile(
            id = "punch",
            label = "Punch",
            description = "Tight sub-bass kick with sparkling detail",
            gains = listOf(3.5, 3.0, 1.0, -1.0, -0.5, 0.5, 1.5, 2.5, 2.5, 2.0),
            preampDb = -4.0,
            bassBoost = 350,
            virtualizer = 120,
        ),
        ClarityProfile(
            id = "reference",
            label = "Bit-Exact",
            description = "Flat 0 dB reference path with effects bypassed",
            gains = List(10) { 0.0 },
            preampDb = 0.0,
            bassBoost = 0,
            virtualizer = 0,
        ),
    )

    fun fromLocal(spec: LosslessAudioInfo.Spec): Report {
        val lossless = LosslessAudioInfo.isLossless(spec.codec, spec.codec)
        val bits = spec.bitDepth ?: if (lossless) 16 else null
        val sr = spec.sampleRateHz ?: 44100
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
            channels = spec.channels,
            loudnessDb = null,
        )
    }

    fun fromFormat(format: FormatEntity): Report {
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
        val sr = format.sampleRate?.takeIf { it > 0 }
        val bits = if (lossless) 16 else null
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
            channels = 2,
            loudnessDb = format.loudnessDb,
        )
    }

    fun isClipRisk(bandGains: List<Double>, preampDb: Double): Boolean {
        val peakBoost = bandGains.maxOrNull()?.coerceAtLeast(0.0) ?: 0.0
        return peakBoost + preampDb > 0.5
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
            if (sr >= 88200) s += 7
            else if (sr >= 48000) s += 2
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
