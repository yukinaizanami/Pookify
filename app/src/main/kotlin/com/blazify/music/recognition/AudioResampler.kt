package com.blazify.music.recognition

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Data class representing decoded audio data with its properties.
 */
data class DecodedAudio(
    val data: ByteArray,
    val channelCount: Int,
    val sampleRate: Int,
    val pcmEncoding: Int,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false
        other as DecodedAudio
        return data.contentEquals(other.data) &&
                channelCount == other.channelCount &&
                sampleRate == other.sampleRate &&
                pcmEncoding == other.pcmEncoding
    }

    override fun hashCode(): Int {
        var result = data.contentHashCode()
        result = 31 * result + channelCount
        result = 31 * result + sampleRate
        result = 31 * result + pcmEncoding
        return result
    }
}

/**
 * Audio resampler using linear interpolation.
 * Resamples mono 16-bit PCM audio to the required sample rate for fingerprinting.
 */
object AudioResampler {
    private const val TAG = "AudioResampler"

    fun computeRmsAndPeak(pcm16Le: ByteArray, lengthBytes: Int = pcm16Le.size): Pair<Double, Int> {
        val count = (lengthBytes / 2).coerceAtLeast(1)
        var sumSq = 0.0
        var peak = 0
        var i = 0
        while (i + 1 < lengthBytes) {
            val s = ((pcm16Le[i].toInt() and 0xFF) or (pcm16Le[i + 1].toInt() shl 8)).toShort().toInt()
            val a = if (s < 0) -s else s
            if (a > peak) peak = a
            sumSq += s.toDouble() * s.toDouble()
            i += 2
        }
        return kotlin.math.sqrt(sumSq / count) to peak
    }

    /**
     * Fast single-pass linear resampler with DC-offset removal and gentle auto-gain
     * normalization for quiet microphone captures (avoids distortion on loud audio).
     */
    fun resampleAndCondition16kMono(
        rawPcm16Le: ByteArray,
        inputSampleRateHz: Int,
        outputSampleRateHz: Int = 16_000,
    ): ByteArray {
        val inputSamples = rawPcm16Le.size / 2
        if (inputSamples <= 0) return ByteArray(0)

        var sum = 0L
        var peak = 0
        var idx = 0
        while (idx + 1 < rawPcm16Le.size) {
            val s = ((rawPcm16Le[idx].toInt() and 0xFF) or (rawPcm16Le[idx + 1].toInt() shl 8)).toShort().toInt()
            sum += s
            val absS = if (s < 0) -s else s
            if (absS > peak) peak = absS
            idx += 2
        }
        val dcOffset = sum.toDouble() / inputSamples
        // Gently normalize very quiet captures toward healthy FFT headroom without clipping peaks.
        val gain = if (peak in 20..6000) (14_000.0 / peak).coerceAtMost(12.0) else 1.0

        val invRatio = inputSampleRateHz.toDouble() / outputSampleRateHz.toDouble()
        val outputSamples = if (inputSampleRateHz == outputSampleRateHz) {
            inputSamples
        } else {
            (inputSamples.toDouble() / invRatio).toInt().coerceAtLeast(1)
        }
        val out = ByteArray(outputSamples * 2)

        for (i in 0 until outputSamples) {
            val srcPos = if (inputSampleRateHz == outputSampleRateHz) i.toDouble() else i * invRatio
            val srcIdx = srcPos.toInt().coerceAtMost(inputSamples - 1)
            val bytePos = srcIdx * 2
            val s0 = ((rawPcm16Le[bytePos].toInt() and 0xFF) or (rawPcm16Le[bytePos + 1].toInt() shl 8)).toShort().toDouble()
            val sampleVal = if (bytePos + 3 < rawPcm16Le.size && inputSampleRateHz != outputSampleRateHz) {
                val frac = srcPos - srcIdx
                val s1 = ((rawPcm16Le[bytePos + 2].toInt() and 0xFF) or (rawPcm16Le[bytePos + 3].toInt() shl 8)).toShort().toDouble()
                s0 * (1.0 - frac) + s1 * frac
            } else {
                s0
            }
            val conditioned = ((sampleVal - dcOffset) * gain).toInt().coerceIn(-32768, 32767)
            val o = i * 2
            out[o] = (conditioned and 0xFF).toByte()
            out[o + 1] = ((conditioned ushr 8) and 0xFF).toByte()
        }
        return out
    }

    /**
     * Applies a 1st-order band-pass filter (~200 Hz .. ~5.5 kHz) to 16 kHz mono PCM
     * to strip room rumble and high-frequency hiss for noisy/speaker captures.
     */
    fun applyMusicBandPass16k(pcm16kLe: ByteArray): ByteArray {
        val samples = pcm16kLe.size / 2
        if (samples < 2) return pcm16kLe

        // High-pass ~200 Hz at 16 kHz: alpha_hp = RC / (RC + dt) ~ 0.927
        val alphaHp = 0.927
        // Low-pass ~5500 Hz at 16 kHz: alpha_lp = dt / (RC + dt) ~ 0.683
        val alphaLp = 0.683

        val out = ByteArray(samples * 2)
        var prevIn = 0.0
        var prevHp = 0.0
        var prevLp = 0.0

        for (i in 0 until samples) {
            val idx = i * 2
            val x = ((pcm16kLe[idx].toInt() and 0xFF) or (pcm16kLe[idx + 1].toInt() shl 8)).toShort().toDouble()
            val hp = alphaHp * (prevHp + x - prevIn)
            prevIn = x
            prevHp = hp
            val lp = prevLp + alphaLp * (hp - prevLp)
            prevLp = lp
            val clamped = lp.toInt().coerceIn(-32768, 32767)
            out[idx] = (clamped and 0xFF).toByte()
            out[idx + 1] = ((clamped ushr 8) and 0xFF).toByte()
        }
        return out
    }

    suspend fun resample(
        decodedAudio: DecodedAudio,
        outputSampleRate: Int
    ): Result<DecodedAudio> = withContext(Dispatchers.Default) {
        if (decodedAudio.sampleRate == outputSampleRate) {
            Timber.tag(TAG).d("Sample rate already matches (%dHz), skipping resample", outputSampleRate)
            return@withContext Result.success(decodedAudio)
        }

        try {
            Timber.tag(TAG).d("Resampling: %dHz → %dHz, %d bytes input", decodedAudio.sampleRate, outputSampleRate, decodedAudio.data.size)

            val inputSamples = shortArrayFromByteArray(decodedAudio.data)
            val ratio = outputSampleRate.toDouble() / decodedAudio.sampleRate
            val outputLength = (inputSamples.size * ratio).toInt()
            val outputSamples = ShortArray(outputLength)

            for (i in 0 until outputLength) {
                ensureActive()
                val srcPos = i / ratio
                val srcIndex = srcPos.toInt()
                val fraction = srcPos - srcIndex
                val sample = if (srcIndex + 1 < inputSamples.size) {
                    (inputSamples[srcIndex] * (1.0 - fraction) + inputSamples[srcIndex + 1] * fraction).toInt().toShort()
                } else {
                    inputSamples[srcIndex]
                }
                outputSamples[i] = sample
            }

            val resampledData = byteArrayFromShortArray(outputSamples)
            Timber.tag(TAG).d("Resampling complete: %d bytes output, %dHz, %d channels", resampledData.size, outputSampleRate, decodedAudio.channelCount)

            Result.success(DecodedAudio(
                data = resampledData,
                channelCount = decodedAudio.channelCount,
                sampleRate = outputSampleRate,
                pcmEncoding = decodedAudio.pcmEncoding,
            ))
        } catch (e: Exception) {
            Timber.tag(TAG).e(e, "Audio resampling failed")
            ensureActive()
            Result.failure(e)
        }
    }

    private fun shortArrayFromByteArray(data: ByteArray): ShortArray {
        val shorts = ShortArray(data.size / 2)
        ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(shorts)
        return shorts
    }

    private fun byteArrayFromShortArray(shorts: ShortArray): ByteArray {
        val bytes = ByteArray(shorts.size * 2)
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(shorts)
        return bytes
    }
}
