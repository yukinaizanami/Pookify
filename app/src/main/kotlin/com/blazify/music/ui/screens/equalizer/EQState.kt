package com.blazify.music.ui.screens.equalizer

import com.blazify.music.eq.AudioOutputEngine
import com.blazify.music.eq.data.SavedEQProfile

/**
 * UI State for EQ Screen
 */
data class EQState(
    val profiles: List<SavedEQProfile> = emptyList(),
    val activeProfileId: String? = null,
    val importStatus: String? = null,
    val error: String? = null,
    /** Number of active graphic EQ bands (10 or 32). */
    val bandCount: Int = 10,
    /** Gains of the graphic EQ editor, in dB, one per active frequency entry. */
    val bandGains: List<Double> = List(10) { 0.0 },
    val preamp: Double = 0.0,
    /** Which built-in preset the current gains match, or null once edited away. */
    val presetId: String? = com.blazify.music.eq.data.EqPresets.FLAT_ID,
    /** Whether the graphic EQ editor is driving playback. */
    val eqEnabled: Boolean = false,
    /** Dedicated Poweramp-style Tone shelves (dB) separate from EQ bands. */
    val toneBassDb: Double = 0.0,
    val toneTrebleDb: Double = 0.0,
    /** Stereo width multiplier (0.0 = mono, 1.0 = natural, 2.0 = wide). */
    val stereoWidth: Double = 1.0,
    /** Stereo L/R balance (-1.0 = left, 0.0 = center, +1.0 = right). */
    val stereoBalance: Double = 0.0,
    /** Soft anti-clip limiter & headphone crossfeed flags. */
    val limiterEnabled: Boolean = true,
    val crossfeedEnabled: Boolean = false,
    /** Master Poweramp-style audio processing (DVC makeup, presence shelves, soft limiter). */
    val powerampProcessing: Boolean = true,
    /** Live output driver & Signal-Path telemetry settings. */
    val outputMode: AudioOutputEngine.OutputMode = AudioOutputEngine.OutputMode.AUTO,
    val dspPrecision: AudioOutputEngine.DspPrecision = AudioOutputEngine.DspPrecision.FLOAT64,
    val targetSampleRateHz: Int = 0,
    val targetBitDepth: Int = 0,
    val usbBitPerfectBypass: Boolean = false,
    val hiResFloatPref: Boolean = true,
)