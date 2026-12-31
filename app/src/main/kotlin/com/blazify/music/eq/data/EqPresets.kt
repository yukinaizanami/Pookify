/**
 * Blazify Project (C) 2026
 * Licensed under GPL-3.0 | See NOTICE for contributors
 */

package com.blazify.music.eq.data

import com.blazify.music.R

/**
 * Built-in equalizer presets.
 *
 * The engine underneath is fully parametric, but presets are expressed on the
 * familiar ten-band graphic layout so the UI can show one slider per band and
 * users get the curve they expect from other players.
 */
object EqPresets {

    /** ISO centre frequencies, the same ten every graphic EQ uses. */
    val FREQUENCIES = listOf(31.25, 62.5, 125.0, 250.0, 500.0, 1000.0, 2000.0, 4000.0, 8000.0, 16000.0)

    /** Standard 32-band 1/3-octave ISO frequencies (Poweramp-grade precision). */
    val FREQUENCIES_32 = listOf(
        16.0, 20.0, 25.0, 31.5, 40.0, 50.0, 63.0, 80.0,
        100.0, 125.0, 160.0, 200.0, 250.0, 315.0, 400.0, 500.0,
        630.0, 800.0, 1000.0, 1250.0, 1600.0, 2000.0, 2500.0, 3150.0,
        4000.0, 5000.0, 6300.0, 8000.0, 10000.0, 12500.0, 16000.0, 20000.0,
    )

    /** Widened slightly from the default so neighbouring bands overlap smoothly. */
    private const val BAND_Q_10 = 1.41
    private const val BAND_Q_32 = 4.32

    const val FLAT_ID = "flat"

    fun frequenciesFor(bandCount: Int): List<Double> =
        if (bandCount == 32) FREQUENCIES_32 else FREQUENCIES

    fun bandQFor(bandCount: Int): Double =
        if (bandCount == 32) BAND_Q_32 else BAND_Q_10

    /**
     * Smoothly interpolates gains from one frequency grid to another in log-frequency space
     * so switching between 10-band and 32-band preserves the user's EQ curve.
     */
    fun resampleGains(
        sourceFreqs: List<Double>,
        sourceGains: List<Double>,
        targetFreqs: List<Double>,
    ): List<Double> {
        if (sourceFreqs.isEmpty() || sourceGains.isEmpty()) return List(targetFreqs.size) { 0.0 }
        if (sourceFreqs.size == targetFreqs.size && sourceFreqs == targetFreqs) {
            return targetFreqs.indices.map { sourceGains.getOrElse(it) { 0.0 } }
        }
        val logSrc = sourceFreqs.map { kotlin.math.ln(it) }
        return targetFreqs.map { f ->
            val lf = kotlin.math.ln(f)
            when {
                lf <= logSrc.first() -> sourceGains.first()
                lf >= logSrc.last() -> sourceGains.last()
                else -> {
                    val hi = logSrc.indexOfFirst { it >= lf }.coerceAtLeast(1)
                    val lo = hi - 1
                    val span = (logSrc[hi] - logSrc[lo]).coerceAtLeast(1e-9)
                    val t = (lf - logSrc[lo]) / span
                    val g0 = sourceGains.getOrElse(lo) { 0.0 }
                    val g1 = sourceGains.getOrElse(hi) { 0.0 }
                    g0 + (g1 - g0) * t
                }
            }
        }
    }

    data class EqPreset(
        val id: String,
        val nameRes: Int,
        /** One gain in dB per entry in [FREQUENCIES]. */
        val gains: List<Double>,
    ) {
        fun gainsFor(bandCount: Int): List<Double> =
            if (bandCount == 32) resampleGains(FREQUENCIES, gains, FREQUENCIES_32) else gains

        fun toBands(bandCount: Int = 10): List<ParametricEQBand> {
            val freqs = frequenciesFor(bandCount)
            val resolved = gainsFor(bandCount)
            val q = bandQFor(bandCount)
            return freqs.mapIndexed { index, frequency ->
                ParametricEQBand(
                    frequency = frequency,
                    gain = resolved.getOrElse(index) { 0.0 },
                    q = q,
                    filterType = FilterType.PK,
                )
            }
        }

        /**
         * Headroom so boosted bands cannot clip. Only positive gain needs
         * compensating; a preset that only cuts leaves the preamp alone.
         */
        fun suggestedPreamp(): Double = -maxOf(0.0, gains.maxOrNull() ?: 0.0)
    }

    val ALL = listOf(
        EqPreset(FLAT_ID, R.string.eq_preset_flat, List(10) { 0.0 }),
        EqPreset("bass_boost", R.string.eq_preset_bass_boost, listOf(7.0, 6.0, 4.0, 2.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0)),
        EqPreset("treble_boost", R.string.eq_preset_treble_boost, listOf(0.0, 0.0, 0.0, 0.0, 0.0, 1.0, 3.0, 5.0, 6.0, 7.0)),
        EqPreset("vocal", R.string.eq_preset_vocal, listOf(-2.0, -1.0, 0.0, 2.0, 4.0, 4.0, 3.0, 2.0, 0.0, -1.0)),
        EqPreset("rock", R.string.eq_preset_rock, listOf(5.0, 4.0, 3.0, 1.0, -1.0, -1.0, 2.0, 3.0, 4.0, 4.0)),
        EqPreset("pop", R.string.eq_preset_pop, listOf(-1.0, 0.0, 2.0, 4.0, 4.0, 2.0, 0.0, -1.0, -1.0, -1.0)),
        EqPreset("hip_hop", R.string.eq_preset_hip_hop, listOf(6.0, 5.0, 2.0, 3.0, -1.0, -1.0, 1.0, 2.0, 3.0, 4.0)),
        EqPreset("electronic", R.string.eq_preset_electronic, listOf(5.0, 4.0, 1.0, 0.0, -2.0, 2.0, 1.0, 1.0, 4.0, 5.0)),
        EqPreset("jazz", R.string.eq_preset_jazz, listOf(4.0, 3.0, 1.0, 2.0, -1.0, -1.0, 0.0, 1.0, 3.0, 4.0)),
        EqPreset("classical", R.string.eq_preset_classical, listOf(5.0, 4.0, 3.0, 2.0, -1.0, -1.0, 0.0, 2.0, 3.0, 4.0)),
        EqPreset("acoustic", R.string.eq_preset_acoustic, listOf(4.0, 3.0, 2.0, 1.0, 1.0, 1.0, 2.0, 3.0, 3.0, 2.0)),
        EqPreset("loudness", R.string.eq_preset_loudness, listOf(6.0, 4.0, 1.0, 0.0, -1.0, 0.0, 1.0, 3.0, 5.0, 6.0)),
        EqPreset("podcast", R.string.eq_preset_podcast, listOf(-4.0, -3.0, -1.0, 2.0, 4.0, 4.0, 3.0, 1.0, -1.0, -3.0)),
    )

    /**
     * Whichever preset these gains match, or null once the user has edited away
     * from all of them. Compared loosely because gains round-trip through the
     * slider as floats.
     */
    fun matching(gains: List<Double>): EqPreset? = ALL.firstOrNull { preset ->
        val target = preset.gainsFor(gains.size)
        target.size == gains.size &&
            target.indices.all { kotlin.math.abs(target[it] - gains[it]) < 0.05 }
    }
}
