package com.blazify.music.eq

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import com.blazify.music.db.entities.FormatEntity
import com.blazify.music.eq.AudioOutputEngine
import com.blazify.music.eq.audio.CustomEqualizerAudioProcessor
import com.blazify.music.eq.data.EqPresets
import com.blazify.music.eq.data.ParametricEQ
import com.blazify.music.utils.LosslessAudioInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class PowerampEqDspTest {

    @Test
    fun eqPresets_hasExact32IsoBands_andResamplesSmoothly() {
        assertEquals(32, EqPresets.FREQUENCIES_32.size)
        assertEquals(16.0, EqPresets.FREQUENCIES_32.first(), 0.001)
        assertEquals(20_000.0, EqPresets.FREQUENCIES_32.last(), 0.001)

        val bassPreset = EqPresets.ALL.first { it.id == "bass_boost" }
        val bands32 = bassPreset.toBands(32)
        assertEquals(32, bands32.size)
        assertTrue(bands32.first().gain >= 6.9)
        assertEquals(0.0, bands32.last().gain, 0.05)

        val roundTrip = EqPresets.resampleGains(
            EqPresets.FREQUENCIES_32,
            bands32.map { it.gain },
            EqPresets.FREQUENCIES,
        )
        assertEquals(10, roundTrip.size)
        assertEquals(bassPreset.gains.first(), roundTrip.first(), 0.25)
    }

    @Test
    fun processor_supports24BitAndFloatPcm_with32BandsAndSoftLimiter() {
        val processor = CustomEqualizerAudioProcessor()
        val preset32 = EqPresets.ALL.first { it.id == "rock" }
        processor.applyProfile(ParametricEQ(preamp = 8.0, bands = preset32.toBands(32)))
        processor.applyDspSettings(
            CustomEqualizerAudioProcessor.DspSettings(
                limiterEnabled = true,
                crossfeedEnabled = true,
                toneBassDb = 6.0,
                toneTrebleDb = 4.0,
            ),
        )

        val floatFmt = AudioProcessor.AudioFormat(96_000, 2, C.ENCODING_PCM_FLOAT)
        assertEquals(floatFmt, processor.configure(floatFmt))

        val frames = 256
        val input = ByteBuffer.allocateDirect(frames * 2 * 4).order(ByteOrder.nativeOrder())
        for (i in 0 until frames) {
            val s = (0.75 * sin(2 * PI * 100.0 * i / 96_000.0)).toFloat()
            input.putFloat(s)
            input.putFloat(s)
        }
        input.flip()

        processor.queueInput(input)
        val out = processor.output
        assertEquals(frames * 2 * 4, out.remaining())
        while (out.hasRemaining()) {
            val v = out.float
            assertTrue("Sample must be finite and soft-limited <= 1.0, got $v", v.isFinite() && abs(v) <= 1.0f)
        }

        val pcm24Fmt = AudioProcessor.AudioFormat(96_000, 2, C.ENCODING_PCM_24BIT)
        assertEquals(pcm24Fmt, processor.configure(pcm24Fmt))
        val in24 = ByteBuffer.allocateDirect(64 * 2 * 3).order(ByteOrder.nativeOrder())
        repeat(64 * 2) {
            in24.put(0x00)
            in24.put(0x00)
            in24.put(0x20)
        }
        in24.flip()
        processor.queueInput(in24)
        assertEquals(64 * 2 * 3, processor.output.remaining())
    }

    @Test
    fun processor_appliesStereoBalance_toSilenceRightChannelWhenPannedLeft() {
        val processor = CustomEqualizerAudioProcessor()
        processor.applyDspSettings(
            CustomEqualizerAudioProcessor.DspSettings(
                limiterEnabled = true,
                stereoBalance = -1.0,
            ),
        )
        val fmt = AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_16BIT)
        processor.configure(fmt)

        val frames = 32
        val input = ByteBuffer.allocateDirect(frames * 4).order(ByteOrder.nativeOrder())
        repeat(frames) {
            input.putShort(12000)
            input.putShort(12000)
        }
        input.flip()

        processor.queueInput(input)
        val out = processor.output
        assertEquals(frames * 4, out.remaining())
        repeat(frames) {
            val l = out.short
            val r = out.short
            assertTrue("Left channel should stay audible: $l", l > 5000)
            assertEquals("Right channel should be muted at -1.0 balance", 0, r.toInt())
        }
    }

    @Test
    fun processor_bitExactBypass_leavesSamplesUntouched() {
        val processor = CustomEqualizerAudioProcessor()
        processor.applyProfile(ParametricEQ(preamp = 10.0, bands = EqPresets.ALL.first { it.id == "bass_boost" }.toBands(32)))
        processor.applyDspSettings(
            CustomEqualizerAudioProcessor.DspSettings(
                toneBassDb = 9.0,
                stereoBalance = -1.0,
                bitExactBypass = true,
            ),
        )
        val fmt = AudioProcessor.AudioFormat(96_000, 2, C.ENCODING_PCM_16BIT)
        processor.configure(fmt)

        val input = ByteBuffer.allocateDirect(8).order(ByteOrder.nativeOrder())
        input.putShort(1234).putShort(-5678).putShort(2345).putShort(-6789).flip()

        processor.queueInput(input)
        val out = processor.output
        assertEquals(8, out.remaining())
        assertEquals(1234, out.short.toInt())
        assertEquals(-5678, out.short.toInt())
        assertEquals(2345, out.short.toInt())
        assertEquals(-6789, out.short.toInt())
    }

    @Test
    fun audioOutputEngine_mapsModesBitDepthsAndBufferProviders() {
        assertFalse(AudioOutputEngine.shouldEnableFloatOutput(AudioOutputEngine.OutputMode.COMPAT_16BIT, 0, true))
        assertFalse(AudioOutputEngine.shouldEnableFloatOutput(AudioOutputEngine.OutputMode.AUTO, 16, true))
        assertTrue(AudioOutputEngine.shouldEnableFloatOutput(AudioOutputEngine.OutputMode.AAUDIO_HIRES, 0, false))
        assertTrue(AudioOutputEngine.shouldEnableFloatOutput(AudioOutputEngine.OutputMode.AUTO, 24, false))
        assertEquals("96 kHz", AudioOutputEngine.formatSampleRateLabel(96000))
        assertEquals("24-bit PCM", AudioOutputEngine.formatBitDepthLabel(24))
        assertTrue(AudioOutputEngine.bufferSizeProvider(250).getBufferSizeInBytes(4096, C.ENCODING_PCM_FLOAT, 0, 1, 96_000, 4, 1.0) > 0)
    }

    @Test
    fun fidelityAndSpScore_neverInflateLossyAndReflectRealSignalPath() {
        val opusStream = FormatEntity(
            id = "track-opus",
            itag = 251,
            mimeType = "audio/webm; codecs=\"opus\"",
            codecs = "opus",
            bitrate = 140_000,
            sampleRate = 48_000,
            contentLength = 0L,
            loudnessDb = -4.2,
            playbackUrl = null,
        )
        // Mixer float output must NOT inflate a 16-bit/lossy stream into a 32-bit Hi-Res score.
        val mixerFloatPcm = CustomEqualizerAudioProcessor.ActivePcmFormat(
            sampleRateHz = 48_000,
            channelCount = 2,
            bitDepth = 32,
            isFloat = true,
            encodingName = "32-bit Float",
        )
        val opusReport = AudioFidelityEngine.fromFormat(opusStream, mixerFloatPcm)
        assertFalse(opusReport.isLossless)
        assertTrue("Lossy OPUS must stay strictly below lossless scores (< 78), was ${opusReport.score}", opusReport.score in 50..77)

        val hiResFlacReport = AudioFidelityEngine.fromLocal(
            LosslessAudioInfo.Spec(
                codec = "FLAC",
                sampleRateHz = 96_000,
                bitDepth = 24,
                channels = 2,
                bitrateKbps = 2900,
            ),
            mixerFloatPcm,
        )
        assertTrue(hiResFlacReport.isLossless)
        assertEquals("Studio Master", hiResFlacReport.tier)
        assertTrue(hiResFlacReport.score >= 97)

        val usbDac = AudioOutputEngine.OutputDeviceReport(
            deviceName = "FiiO USB DAC",
            deviceTypeLabel = "USB DAC",
            isUsbDac = true,
            supportedSampleRates = listOf(44100, 48000, 96000, 192000),
            supportedBitDepths = listOf(16, 24, 32),
            supportsBitPerfectUsb = true,
            bitPerfectActive = true,
        )
        val bitPerfectSp = AudioFidelityEngine.evaluateSignalPath(
            source = hiResFlacReport,
            device = usbDac,
            outputMode = AudioOutputEngine.OutputMode.USB_DAC_DIRECT,
            dspPrecision = AudioOutputEngine.DspPrecision.FLOAT64,
            targetSampleRateHz = 0,
            targetBitDepth = 0,
            usbBitPerfectBypass = true,
            hiResFloatPref = true,
            eqEnabled = false,
            bandGains = List(10) { 0.0 },
            preampDb = 0.0,
            toneBassDb = 0.0,
            toneTrebleDb = 0.0,
            stereoWidth = 1.0,
            stereoBalance = 0.0,
            crossfeedEnabled = false,
            limiterEnabled = true,
        )
        assertTrue(bitPerfectSp.bitPerfect)
        assertEquals(100, bitPerfectSp.spScore)

        val btDevice = AudioOutputEngine.OutputDeviceReport(
            deviceName = "BT Headphones",
            deviceTypeLabel = "Bluetooth A2DP",
            isUsbDac = false,
            supportedSampleRates = listOf(44100, 48000),
            supportedBitDepths = listOf(16),
            supportsBitPerfectUsb = false,
            bitPerfectActive = false,
        )
        val clippingBtSp = AudioFidelityEngine.evaluateSignalPath(
            source = hiResFlacReport,
            device = btDevice,
            outputMode = AudioOutputEngine.OutputMode.COMPAT_16BIT,
            dspPrecision = AudioOutputEngine.DspPrecision.FLOAT32,
            targetSampleRateHz = 44100,
            targetBitDepth = 16,
            usbBitPerfectBypass = false,
            hiResFloatPref = false,
            eqEnabled = true,
            bandGains = listOf(6.0, 4.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0),
            preampDb = 0.0,
            toneBassDb = 6.0,
            toneTrebleDb = 0.0,
            stereoWidth = 1.0,
            stereoBalance = 0.0,
            crossfeedEnabled = false,
            limiterEnabled = false,
        )
        assertTrue(clippingBtSp.clipRisk)
        assertEquals("Clip Risk", clippingBtSp.tier)
        assertTrue("Clipping + 16-bit BT compat should penalize SP score sharply: ${clippingBtSp.spScore}", clippingBtSp.spScore < 50)
    }

    @Test
    fun processor_appliesPreampWithFlatBands_andLimitsLoudPeaks() {
        val processor = CustomEqualizerAudioProcessor()
        processor.applyProfile(ParametricEQ(preamp = 9.0, bands = emptyList()))
        processor.applyDspSettings(
            CustomEqualizerAudioProcessor.DspSettings(
                limiterEnabled = true,
            ),
        )
        val fmt = AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_FLOAT)
        processor.configure(fmt)

        val frames = 64
        val input = ByteBuffer.allocateDirect(frames * 2 * 4).order(ByteOrder.nativeOrder())
        repeat(frames) {
            input.putFloat(0.25f)
            input.putFloat(-0.25f)
        }
        input.flip()

        processor.queueInput(input)
        val out = processor.output
        assertEquals(frames * 2 * 4, out.remaining())
        val firstL = out.float
        val firstR = out.float
        assertTrue("Preamp +9 dB should amplify flat input cleanly above 0.45f, got $firstL", firstL > 0.45f && firstL <= 1.0f)
        assertTrue("Negative channel should remain symmetric and limited, got $firstR", firstR < -0.45f && firstR >= -1.0f)

        val poweramp = AudioFidelityEngine.CLARITY_PROFILES.first { it.id == "poweramp" }
        assertTrue(poweramp.preampDb > 0.0 && poweramp.loudnessBoostMb > 0)
    }

    @Test
    fun processor_powerampProcessing_enhancesFlatOutputAndRespectsBitExactBypass() {
        val processor = CustomEqualizerAudioProcessor()
        processor.applyDspSettings(
            CustomEqualizerAudioProcessor.DspSettings(
                limiterEnabled = true,
                powerampProcessing = true,
            ),
        )
        val fmt = AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_FLOAT)
        processor.configure(fmt)

        val frames = 128
        val input = ByteBuffer.allocateDirect(frames * 2 * 4).order(ByteOrder.nativeOrder())
        for (i in 0 until frames) {
            val s = (0.30 * sin(2 * PI * 120.0 * i / 48_000.0)).toFloat()
            input.putFloat(s)
            input.putFloat(s * 0.9f)
        }
        input.flip()

        processor.queueInput(input)
        val out = processor.output
        assertEquals(frames * 2 * 4, out.remaining())
        var peak = 0f
        while (out.hasRemaining()) {
            val v = out.float
            assertTrue("Poweramp output must be finite and safely soft-limited <= 1.0, got $v", v.isFinite() && abs(v) <= 1.0f)
            peak = maxOf(peak, abs(v))
        }
        assertTrue("Poweramp processing should raise RMS/peak cleanly above input 0.30f, got $peak", peak > 0.36f)
    }
}
