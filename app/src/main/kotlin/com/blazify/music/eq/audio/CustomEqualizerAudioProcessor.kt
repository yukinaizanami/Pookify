package com.blazify.music.eq.audio

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import com.blazify.music.eq.data.FilterType
import com.blazify.music.eq.data.ParametricEQ
import com.blazify.music.eq.data.ParametricEQBand
import timber.log.Timber
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.tanh

/**
 * Custom Poweramp-style audio processor for ExoPlayer:
 * - Unlimited parametric / 10-band / 32-band ISO biquad filters (PK / LSC / HSC)
 * - Dedicated Bass (LSC 90 Hz) & Treble (HSC 10 kHz) tone shelves
 * - Headphone acoustic crossfeed (700 Hz 1-pole lowpass cross-channel blend)
 * - Mid/Side stereo width & L/R balance
 * - Anti-clip soft-knee limiter
 * - Native 16-bit, 24-bit, 32-bit, and 32-bit float PCM support for Hi-Res FLAC
 */
@UnstableApi
@SuppressWarnings("Deprecated")
class CustomEqualizerAudioProcessor : AudioProcessor {

    data class ActivePcmFormat(
        val sampleRateHz: Int,
        val channelCount: Int,
        val bitDepth: Int,
        val isFloat: Boolean,
        val encodingName: String,
    )

    @Volatile
    var onFormatConfigured: ((ActivePcmFormat) -> Unit)? = null

    data class DspSettings(
        val limiterEnabled: Boolean = true,
        val crossfeedEnabled: Boolean = false,
        val toneBassDb: Double = 0.0,
        val toneTrebleDb: Double = 0.0,
        val stereoWidth: Double = 1.0,
        val stereoBalance: Double = 0.0,
        val bitExactBypass: Boolean = false,
        val float32Precision: Boolean = false,
        val powerampProcessing: Boolean = false,
    ) {
        val hasActiveProcessing: Boolean
            get() = !bitExactBypass && (
                powerampProcessing ||
                    abs(toneBassDb) > 0.05 ||
                    abs(toneTrebleDb) > 0.05 ||
                    crossfeedEnabled ||
                    abs(stereoWidth - 1.0) > 0.01 ||
                    abs(stereoBalance) > 0.01
                )
    }

    private var sampleRate = 0
    private var channelCount = 0
    private var encoding = C.ENCODING_INVALID
    private var isActive = false
    private var equalizerEnabled = false

    private var inputBuffer: ByteBuffer = EMPTY_BUFFER
    private var outputBuffer: ByteBuffer = EMPTY_BUFFER
    private var buffer: ByteBuffer = EMPTY_BUFFER
    private var inputEnded = false

    @Volatile
    private var filters: List<BiquadFilter> = emptyList()

    @Volatile
    private var toneFilters: List<BiquadFilter> = emptyList()

    @Volatile
    private var preampGain: Double = 1.0

    @Volatile
    private var dspSettings: DspSettings = DspSettings()

    // Scalar state for 1-pole crossfeed lowpass (audio thread only, zero allocation).
    private var crossfeedLpLeft: Double = 0.0
    private var crossfeedLpRight: Double = 0.0
    private var crossfeedAlpha: Double = 0.09

    private var currentProfile: ParametricEQ? = null

    companion object {
        private const val TAG = "CustomEqualizerAudioProcessor"
        private const val TONE_BASS_HZ = 90.0
        private const val TONE_TREBLE_HZ = 10_000.0
        private const val TONE_Q = 0.707
        private const val POWERAMP_MAKEUP_GAIN = 1.16 // +1.29 dB clean Poweramp presence headroom without clipping
        private const val POWERAMP_BASS_PRESENCE_DB = 1.0
        private const val POWERAMP_TREBLE_PRESENCE_DB = 1.0
        private const val POWERAMP_STEREO_WIDTH = 1.05
        private const val LIMITER_KNEE = 0.94
        private const val LIMITER_HEADROOM = 1.0 - LIMITER_KNEE
        private const val CROSSFEED_CUTOFF_HZ = 700.0
        private const val CROSSFEED_FEED_LEVEL = 0.28
        private val EMPTY_BUFFER: ByteBuffer = ByteBuffer.allocateDirect(0).order(ByteOrder.nativeOrder())

        fun applySoftLimiter(sample: Double): Double {
            val mag = abs(sample)
            if (mag <= LIMITER_KNEE) return sample
            val excess = (mag - LIMITER_KNEE) / LIMITER_HEADROOM
            return sign(sample) * (LIMITER_KNEE + LIMITER_HEADROOM * tanh(excess))
        }
    }

    private fun replaceOutputBuffer(size: Int) {
        if (buffer.capacity() < size) {
            buffer = ByteBuffer.allocateDirect(size).order(ByteOrder.nativeOrder())
        } else {
            buffer.clear()
        }
        outputBuffer = buffer
    }

    @Synchronized
    fun applyProfile(parametricEQ: ParametricEQ) {
        currentProfile = parametricEQ
        equalizerEnabled = true

        if (sampleRate == 0) {
            Timber.tag(TAG)
                .d("Not configured yet; holding profile with ${parametricEQ.bands.size} bands")
            return
        }

        preampGain = 10.0.pow(parametricEQ.preamp / 20.0)
        createFilters(parametricEQ.bands)

        Timber.tag(TAG)
            .d("Applied EQ profile with ${filters.size} bands and ${parametricEQ.preamp} dB preamp")
    }

    @Synchronized
    fun applyDspSettings(settings: DspSettings) {
        val prev = dspSettings
        dspSettings = settings
        if (sampleRate > 0 && (
                prev.toneBassDb != settings.toneBassDb ||
                    prev.toneTrebleDb != settings.toneTrebleDb ||
                    prev.powerampProcessing != settings.powerampProcessing
                )
        ) {
            createToneFilters(settings)
        }
    }

    @Synchronized
    fun disable() {
        equalizerEnabled = false
        filters = emptyList()
        preampGain = 1.0
        currentProfile = null
        Timber.tag(TAG).d("Equalizer disabled")
    }

    fun isEnabled(): Boolean = equalizerEnabled

    private fun createFilters(bands: List<ParametricEQBand>) {
        if (sampleRate == 0) return
        filters = bands
            .filter { it.enabled && it.frequency < sampleRate / 2.0 }
            .map { band ->
                BiquadFilter(
                    sampleRate = sampleRate,
                    frequency = band.frequency,
                    gain = band.gain,
                    q = band.q,
                    filterType = band.filterType,
                )
            }
    }

    private fun createToneFilters(settings: DspSettings) {
        if (sampleRate == 0) return
        val built = ArrayList<BiquadFilter>(2)
        val bassDb = (settings.toneBassDb + if (settings.powerampProcessing) POWERAMP_BASS_PRESENCE_DB else 0.0).coerceIn(-12.0, 14.0)
        val trebleDb = (settings.toneTrebleDb + if (settings.powerampProcessing) POWERAMP_TREBLE_PRESENCE_DB else 0.0).coerceIn(-12.0, 14.0)
        if (abs(bassDb) > 0.05 && TONE_BASS_HZ < sampleRate / 2.0) {
            built += BiquadFilter(
                sampleRate = sampleRate,
                frequency = TONE_BASS_HZ,
                gain = bassDb,
                q = TONE_Q,
                filterType = FilterType.LSC,
            )
        }
        if (abs(trebleDb) > 0.05 && TONE_TREBLE_HZ < sampleRate / 2.0) {
            built += BiquadFilter(
                sampleRate = sampleRate,
                frequency = TONE_TREBLE_HZ,
                gain = trebleDb,
                q = TONE_Q,
                filterType = FilterType.HSC,
            )
        }
        toneFilters = built
    }

    override fun configure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        val rateChanged = sampleRate != inputAudioFormat.sampleRate
        sampleRate = inputAudioFormat.sampleRate
        channelCount = inputAudioFormat.channelCount
        encoding = inputAudioFormat.encoding

        if (sampleRate > 0) {
            crossfeedAlpha = (1.0 - exp(-2.0 * PI * CROSSFEED_CUTOFF_HZ / sampleRate)).coerceIn(0.01, 0.5)
        }

        currentProfile?.let { profile ->
            if (rateChanged || filters.isEmpty()) {
                preampGain = 10.0.pow(profile.preamp / 20.0)
                createFilters(profile.bands)
                Timber.tag(TAG).d("Rebuilt ${filters.size} filters for ${sampleRate}Hz")
            }
        }
        if (rateChanged || toneFilters.isEmpty()) {
            createToneFilters(dspSettings)
        }

        val supportedEncoding = encoding == C.ENCODING_PCM_16BIT ||
            encoding == C.ENCODING_PCM_24BIT ||
            encoding == C.ENCODING_PCM_32BIT ||
            encoding == C.ENCODING_PCM_FLOAT
        if (!supportedEncoding || channelCount !in 1..2) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }

        val (bits, isFloat, encName) = when (encoding) {
            C.ENCODING_PCM_24BIT -> Triple(24, false, "24-bit PCM")
            C.ENCODING_PCM_32BIT -> Triple(32, false, "32-bit PCM")
            C.ENCODING_PCM_FLOAT -> Triple(32, true, "32-bit Float")
            else -> Triple(16, false, "16-bit PCM")
        }
        onFormatConfigured?.invoke(
            ActivePcmFormat(
                sampleRateHz = sampleRate,
                channelCount = channelCount,
                bitDepth = bits,
                isFloat = isFloat,
                encodingName = encName,
            ),
        )

        isActive = true
        return inputAudioFormat
    }

    override fun isActive(): Boolean = isActive

    override fun queueInput(inputBuffer: ByteBuffer) {
        val settings = dspSettings
        val eqActive = !settings.bitExactBypass && equalizerEnabled && filters.isNotEmpty()
        val hasPreamp = !settings.bitExactBypass && equalizerEnabled && abs(preampGain - 1.0) > 0.001
        if (!eqActive && !hasPreamp && !settings.hasActiveProcessing) {
            val remaining = inputBuffer.remaining()
            if (remaining == 0) return
            replaceOutputBuffer(remaining)
            outputBuffer.put(inputBuffer)
            outputBuffer.flip()
            return
        }

        val inputSize = inputBuffer.remaining()
        if (inputSize == 0) return

        replaceOutputBuffer(inputSize)
        processAudioBuffer(inputBuffer, outputBuffer, settings, eqActive)
        outputBuffer.flip()
    }

    private fun bytesPerSample(enc: Int): Int = when (enc) {
        C.ENCODING_PCM_16BIT -> 2
        C.ENCODING_PCM_24BIT -> 3
        C.ENCODING_PCM_32BIT, C.ENCODING_PCM_FLOAT -> 4
        else -> 2
    }

    private fun readNormalizedSample(input: ByteBuffer, enc: Int): Double = when (enc) {
        C.ENCODING_PCM_16BIT -> input.getShort().toDouble() / 32768.0
        C.ENCODING_PCM_24BIT -> {
            val b0 = input.get().toInt() and 0xFF
            val b1 = input.get().toInt() and 0xFF
            val b2 = input.get().toInt() // signed high byte
            val raw = if (input.order() == ByteOrder.LITTLE_ENDIAN) {
                (b2 shl 16) or (b1 shl 8) or b0
            } else {
                (b0.toByte().toInt() shl 16) or (b1 shl 8) or (b2 and 0xFF)
            }
            raw.toDouble() / 8388608.0
        }
        C.ENCODING_PCM_32BIT -> input.getInt().toDouble() / 2147483648.0
        C.ENCODING_PCM_FLOAT -> input.getFloat().toDouble()
        else -> 0.0
    }

    private fun writeNormalizedSample(output: ByteBuffer, enc: Int, sample: Double, limiter: Boolean) {
        val shaped = if (limiter) applySoftLimiter(sample) else sample.coerceIn(-1.0, 1.0)
        when (enc) {
            C.ENCODING_PCM_16BIT -> {
                val s = (shaped * 32768.0).coerceIn(-32768.0, 32767.0).toInt().toShort()
                output.putShort(s)
            }
            C.ENCODING_PCM_24BIT -> {
                val v = (shaped * 8388608.0).coerceIn(-8388608.0, 8388607.0).toInt()
                if (output.order() == ByteOrder.LITTLE_ENDIAN) {
                    output.put((v and 0xFF).toByte())
                    output.put(((v shr 8) and 0xFF).toByte())
                    output.put(((v shr 16) and 0xFF).toByte())
                } else {
                    output.put(((v shr 16) and 0xFF).toByte())
                    output.put(((v shr 8) and 0xFF).toByte())
                    output.put((v and 0xFF).toByte())
                }
            }
            C.ENCODING_PCM_32BIT -> {
                val v = (shaped * 2147483648.0).coerceIn(-2147483648.0, 2147483647.0).toLong().toInt()
                output.putInt(v)
            }
            C.ENCODING_PCM_FLOAT -> {
                output.putFloat(shaped.toFloat())
            }
        }
    }

    private fun processAudioBuffer(
        input: ByteBuffer,
        output: ByteBuffer,
        settings: DspSettings,
        eqActive: Boolean,
    ) {
        val bps = bytesPerSample(encoding)
        val frameCount = input.remaining() / (bps * channelCount)
        val activeEq = if (eqActive) filters else emptyList()
        val activeTone = toneFilters
        val basePreamp = if (!settings.bitExactBypass && equalizerEnabled) preampGain else 1.0
        val preamp = basePreamp * if (!settings.bitExactBypass && settings.powerampProcessing) POWERAMP_MAKEUP_GAIN else 1.0
        val rawWidth = settings.stereoWidth.coerceIn(0.0, 2.0)
        val width = if (!settings.bitExactBypass && settings.powerampProcessing && abs(rawWidth - 1.0) <= 0.01) POWERAMP_STEREO_WIDTH else rawWidth
        val balance = settings.stereoBalance.coerceIn(-1.0, 1.0)
        val leftBalGain = (1.0 - balance).coerceIn(0.0, 1.0)
        val rightBalGain = (1.0 + balance).coerceIn(0.0, 1.0)
        val useWidth = abs(width - 1.0) > 0.01
        val useBalance = abs(balance) > 0.01
        val useCrossfeed = settings.crossfeedEnabled
        val useLimiter = settings.limiterEnabled || settings.powerampProcessing

        repeat(frameCount) {
            if (channelCount == 1) {
                var processed = readNormalizedSample(input, encoding)
                for (filter in activeEq) {
                    processed = filter.processSample(processed)
                }
                for (filter in activeTone) {
                    processed = filter.processSample(processed)
                }
                processed *= preamp
                writeNormalizedSample(output, encoding, processed, useLimiter)
            } else {
                var processedLeft = readNormalizedSample(input, encoding)
                var processedRight = readNormalizedSample(input, encoding)

                for (filter in activeEq) {
                    val (l, r) = filter.processStereo(processedLeft, processedRight)
                    processedLeft = l
                    processedRight = r
                }
                for (filter in activeTone) {
                    val (l, r) = filter.processStereo(processedLeft, processedRight)
                    processedLeft = l
                    processedRight = r
                }

                processedLeft *= preamp
                processedRight *= preamp

                if (useCrossfeed) {
                    crossfeedLpLeft += crossfeedAlpha * (processedLeft - crossfeedLpLeft)
                    crossfeedLpRight += crossfeedAlpha * (processedRight - crossfeedLpRight)
                    val norm = 1.0 / (1.0 + CROSSFEED_FEED_LEVEL)
                    val lOut = (processedLeft + crossfeedLpRight * CROSSFEED_FEED_LEVEL) * norm
                    val rOut = (processedRight + crossfeedLpLeft * CROSSFEED_FEED_LEVEL) * norm
                    processedLeft = lOut
                    processedRight = rOut
                }

                if (useWidth) {
                    val mid = (processedLeft + processedRight) * 0.5
                    val side = (processedLeft - processedRight) * 0.5 * width
                    processedLeft = mid + side
                    processedRight = mid - side
                }

                if (useBalance) {
                    processedLeft *= leftBalGain
                    processedRight *= rightBalGain
                }

                writeNormalizedSample(output, encoding, processedLeft, useLimiter)
                writeNormalizedSample(output, encoding, processedRight, useLimiter)
            }
        }
    }

    override fun getOutput(): ByteBuffer {
        val out = outputBuffer
        outputBuffer = EMPTY_BUFFER
        return out
    }

    override fun isEnded(): Boolean = inputEnded && outputBuffer.remaining() == 0

    @Deprecated("Deprecated in Java")
    override fun flush() {
        outputBuffer = EMPTY_BUFFER
        inputEnded = false
        crossfeedLpLeft = 0.0
        crossfeedLpRight = 0.0
        filters.forEach { it.reset() }
        toneFilters.forEach { it.reset() }
    }

    override fun reset() {
        @Suppress("DEPRECATION")
        flush()
        inputBuffer = EMPTY_BUFFER
        buffer = EMPTY_BUFFER
        sampleRate = 0
        channelCount = 0
        encoding = C.ENCODING_INVALID
        isActive = false
        filters = emptyList()
        toneFilters = emptyList()
    }

    override fun queueEndOfStream() {
        inputEnded = true
    }
}
