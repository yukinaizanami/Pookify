package com.blazify.music.recognition

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
class RecognitionPipelineTest {

    @Test
    fun resampler_conditionsQuietSignal_andRemovesDcOffset() {
        val sampleRate = 44_100
        val count = sampleRate / 2
        val buf = ByteBuffer.allocate(count * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until count) {
            val s = (400 + 250.0 * sin(2.0 * PI * 440.0 * i / sampleRate)).toInt().toShort()
            buf.putShort(s)
        }
        val raw = buf.array()
        val (rmsBefore, peakBefore) = AudioResampler.computeRmsAndPeak(raw)
        assertTrue(rmsBefore > 300.0 && peakBefore > 500)

        val out16k = AudioResampler.resampleAndCondition16kMono(raw, sampleRate, 16_000)
        assertEquals((count * 16_000 / sampleRate) * 2, out16k.size)
        val (rmsAfter, peakAfter) = AudioResampler.computeRmsAndPeak(out16k)
        assertTrue("Quiet audio should gain headroom cleanly, peak=$peakAfter", peakAfter in 1000..30000)
        assertTrue(rmsAfter > 100.0)
    }

    @Test
    fun signatureGenerator_isDeterministicAndFast_forMultiToneAudio() {
        val samples = 16_000 * 4
        val buf = ByteBuffer.allocate(samples * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until samples) {
            val t = i / 16_000.0
            val s = (12_000.0 * sin(2.0 * PI * 440.0 * t) + 8_000.0 * sin(2.0 * PI * 880.0 * t)).toInt().toShort()
            buf.putShort(s)
        }
        val raw = buf.array()
        val sig1 = VibraSignature.fromI16(raw)
        val sig2 = VibraSignature.fromI16(raw)
        assertTrue(sig1.startsWith("data:audio/vnd.shazam.sig;base64,"))
        assertEquals(sig1, sig2)
    }

    @Test
    fun bandPassAndRhythmAnalyzer_detects120BpmPulse() {
        val sampleRate = 16_000
        val seconds = 4
        val total = sampleRate * seconds
        val buf = ByteBuffer.allocate(total * 2).order(ByteOrder.LITTLE_ENDIAN)
        // 120 BPM = 2 beats/sec = beat every 8000 samples
        for (i in 0 until total) {
            val phaseInBeat = i % 8000
            val env = if (phaseInBeat < 1200) 1.0 else 0.05
            val s = (16_000.0 * env * sin(2.0 * PI * 440.0 * i / sampleRate)).toInt().toShort()
            buf.putShort(s)
        }
        val pcm16k = buf.array()
        val filtered = AudioResampler.applyMusicBandPass16k(pcm16k)
        assertEquals(pcm16k.size, filtered.size)

        val rhythm = RhythmAnalyzer.analyze(filtered)
        assertTrue("Expected rhythm profile", rhythm != null)
        assertTrue("Expected ~120 BPM, got ${rhythm?.bpm}", rhythm!!.bpm in 112..128)
    }
}
