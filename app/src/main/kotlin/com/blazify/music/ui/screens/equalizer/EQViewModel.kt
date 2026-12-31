package com.blazify.music.ui.screens.equalizer

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.blazify.music.constants.AudioOutputModeKey
import com.blazify.music.constants.AudioTargetBitDepthKey
import com.blazify.music.constants.AudioTargetSampleRateKey
import com.blazify.music.constants.CrossfeedEnabledKey
import com.blazify.music.constants.DspPrecisionKey
import com.blazify.music.constants.EqBandCountKey
import com.blazify.music.constants.HiResFloatOutputKey
import com.blazify.music.constants.PreampLimiterEnabledKey
import com.blazify.music.constants.PowerampDspEnabledKey
import com.blazify.music.constants.StereoBalanceKey
import com.blazify.music.constants.StereoWidthKey
import com.blazify.music.constants.ToneBassDbKey
import com.blazify.music.constants.ToneTrebleDbKey
import com.blazify.music.constants.UsbBitPerfectBypassKey
import com.blazify.music.eq.AudioEffectsService
import com.blazify.music.eq.AudioOutputEngine
import com.blazify.music.eq.EqualizerService
import com.blazify.music.eq.audio.CustomEqualizerAudioProcessor
import com.blazify.music.eq.data.EQProfileRepository
import com.blazify.music.eq.data.EqPresets
import com.blazify.music.eq.data.ParametricEQBand
import com.blazify.music.eq.data.ParametricEQParser
import com.blazify.music.eq.data.SavedEQProfile
import com.blazify.music.utils.dataStore
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.InputStream
import javax.inject.Inject

/**
 * ViewModel for EQ Screen
 * Manages 10-band / 32-band EQ profiles and Poweramp-style DSP controls.
 */
@HiltViewModel
class EQViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val eqProfileRepository: EQProfileRepository,
    private val equalizerService: EqualizerService,
    private val audioEffectsService: AudioEffectsService,
) : ViewModel() {

    /** Bass boost / surround / reverb, which live on the output session. */
    val effects = audioEffectsService.state
    val activePcmFormat = equalizerService.activePcmFormat

    fun setBassBoost(strength: Int) = audioEffectsService.setBassBoost(strength)

    fun setVirtualizer(strength: Int) = audioEffectsService.setVirtualizer(strength)

    fun setReverbPreset(preset: Int) = audioEffectsService.setReverbPreset(preset)

    fun setLoudnessBoost(gainMb: Int) = audioEffectsService.setLoudnessBoost(gainMb)

    private val _state = MutableStateFlow(EQState())
    val state: StateFlow<EQState> = _state.asStateFlow()

    init {
        loadProfiles()
        restoreState()
        observeOutputPreferences()
    }

    private fun observeOutputPreferences() {
        viewModelScope.launch {
            context.dataStore.data.collect { prefs ->
                val mode = AudioOutputEngine.OutputMode.fromId(prefs[AudioOutputModeKey])
                val precision = AudioOutputEngine.DspPrecision.fromId(prefs[DspPrecisionKey])
                val sr = prefs[AudioTargetSampleRateKey] ?: 0
                val bd = prefs[AudioTargetBitDepthKey] ?: 0
                val bypass = prefs[UsbBitPerfectBypassKey] ?: false
                val hiRes = prefs[HiResFloatOutputKey] ?: true
                _state.update {
                    it.copy(
                        outputMode = mode,
                        dspPrecision = precision,
                        targetSampleRateHz = sr,
                        targetBitDepth = bd,
                        usbBitPerfectBypass = bypass,
                        hiResFloatPref = hiRes,
                    )
                }
            }
        }
    }

    private fun restoreState() {
        viewModelScope.launch {
            val prefs = runCatching { context.dataStore.data.first() }.getOrNull()
            val savedBandCount = if (prefs?.get(EqBandCountKey) == 32) 32 else 10
            val toneBass = (prefs?.get(ToneBassDbKey) ?: 0f).toDouble().coerceIn(-12.0, 12.0)
            val toneTreble = (prefs?.get(ToneTrebleDbKey) ?: 0f).toDouble().coerceIn(-12.0, 12.0)
            val width = (prefs?.get(StereoWidthKey) ?: 1f).toDouble().coerceIn(0.0, 2.0)
            val balance = (prefs?.get(StereoBalanceKey) ?: 0f).toDouble().coerceIn(-1.0, 1.0)
            val limiter = prefs?.get(PreampLimiterEnabledKey) ?: true
            val crossfeed = prefs?.get(CrossfeedEnabledKey) ?: false
            val powerampDsp = prefs?.get(PowerampDspEnabledKey) ?: true

            val existing = eqProfileRepository.getAllProfiles().find { it.id == BAND_PROFILE_ID }
            val freqs = EqPresets.frequenciesFor(savedBandCount)
            val gains = if (existing != null) {
                if (existing.bands.size == savedBandCount) {
                    freqs.map { frequency ->
                        existing.bands.minByOrNull { kotlin.math.abs(it.frequency - frequency) }?.gain ?: 0.0
                    }
                } else {
                    val srcFreqs = existing.bands.map { it.frequency }
                    val srcGains = existing.bands.map { it.gain }
                    EqPresets.resampleGains(srcFreqs, srcGains, freqs)
                }
            } else {
                List(savedBandCount) { 0.0 }
            }

            _state.update {
                it.copy(
                    bandCount = savedBandCount,
                    bandGains = gains,
                    preamp = existing?.preamp ?: 0.0,
                    presetId = EqPresets.matching(gains)?.id,
                    eqEnabled = eqProfileRepository.getActiveProfile()?.id == BAND_PROFILE_ID,
                    toneBassDb = toneBass,
                    toneTrebleDb = toneTreble,
                    stereoWidth = width,
                    stereoBalance = balance,
                    limiterEnabled = limiter,
                    crossfeedEnabled = crossfeed,
                    powerampProcessing = powerampDsp,
                )
            }
            pushDspSettings()
        }
    }

    /** Switches smoothly between 10-band and 32-band ISO graphic EQ while preserving curve shape. */
    fun setBandCount(count: Int) {
        val targetCount = if (count == 32) 32 else 10
        val current = _state.value
        if (current.bandCount == targetCount) return

        val oldFreqs = EqPresets.frequenciesFor(current.bandCount)
        val newFreqs = EqPresets.frequenciesFor(targetCount)
        val resampled = EqPresets.resampleGains(oldFreqs, current.bandGains, newFreqs)

        _state.update {
            it.copy(
                bandCount = targetCount,
                bandGains = resampled,
                presetId = EqPresets.matching(resampled)?.id,
            )
        }
        viewModelScope.launch {
            runCatching { context.dataStore.edit { it[EqBandCountKey] = targetCount } }
        }
        if (current.eqEnabled) {
            applyBandEditor()
        }
    }

    /** Turns the band editor on or off without discarding the gains. */
    fun setEqEnabled(enabled: Boolean) {
        _state.update { it.copy(eqEnabled = enabled) }
        viewModelScope.launch {
            if (enabled) {
                applyBandEditor()
            } else {
                equalizerService.disable()
                eqProfileRepository.setActiveProfile(null)
            }
        }
    }

    fun selectPreset(presetId: String) {
        val preset = EqPresets.ALL.find { it.id == presetId } ?: return
        val count = _state.value.bandCount
        _state.update {
            it.copy(
                bandGains = preset.gainsFor(count),
                preamp = preset.suggestedPreamp(),
                presetId = preset.id,
                eqEnabled = true,
            )
        }
        applyBandEditor()
    }

    fun setBandGain(index: Int, gain: Double) {
        val gains = _state.value.bandGains.toMutableList()
        if (index !in gains.indices) return
        gains[index] = gain.coerceIn(-12.0, 12.0)
        _state.update {
            it.copy(
                bandGains = gains,
                presetId = EqPresets.matching(gains)?.id,
                eqEnabled = true,
            )
        }
        applyBandEditor()
    }

    fun setPreamp(preamp: Double) {
        _state.update { it.copy(preamp = preamp.coerceIn(-12.0, 15.0), eqEnabled = true) }
        applyBandEditor()
    }

    fun resetBands() = selectPreset(EqPresets.FLAT_ID)

    fun applyClarityProfile(profile: com.blazify.music.eq.AudioFidelityEngine.ClarityProfile) {
        val count = _state.value.bandCount
        val gains = if (count == 32) {
            EqPresets.resampleGains(EqPresets.FREQUENCIES, profile.gains, EqPresets.FREQUENCIES_32)
        } else {
            profile.gains
        }
        _state.update {
            it.copy(
                bandGains = gains,
                preamp = profile.preampDb,
                presetId = EqPresets.matching(gains)?.id,
                eqEnabled = true,
            )
        }
        audioEffectsService.setBassBoost(profile.bassBoost)
        audioEffectsService.setVirtualizer(profile.virtualizer)
        audioEffectsService.setLoudnessBoost(profile.loudnessBoostMb)
        applyBandEditor()
    }

    fun setBassKnob(gainDb: Float) {
        val g = gainDb.toDouble().coerceIn(-12.0, 12.0)
        _state.update { it.copy(toneBassDb = g) }
        pushDspSettings()
        persistFloatPref(ToneBassDbKey, g.toFloat())
    }

    fun setTrebleKnob(gainDb: Float) {
        val g = gainDb.toDouble().coerceIn(-12.0, 12.0)
        _state.update { it.copy(toneTrebleDb = g) }
        pushDspSettings()
        persistFloatPref(ToneTrebleDbKey, g.toFloat())
    }

    fun setStereoWidth(width: Float) {
        val w = width.toDouble().coerceIn(0.0, 2.0)
        _state.update { it.copy(stereoWidth = w) }
        pushDspSettings()
        persistFloatPref(StereoWidthKey, w.toFloat())
    }

    fun setStereoBalance(balance: Float) {
        val b = balance.toDouble().coerceIn(-1.0, 1.0)
        _state.update { it.copy(stereoBalance = b) }
        pushDspSettings()
        persistFloatPref(StereoBalanceKey, b.toFloat())
    }

    fun setLimiterEnabled(enabled: Boolean) {
        _state.update { it.copy(limiterEnabled = enabled) }
        pushDspSettings()
        viewModelScope.launch {
            runCatching { context.dataStore.edit { it[PreampLimiterEnabledKey] = enabled } }
        }
    }

    fun setCrossfeedEnabled(enabled: Boolean) {
        _state.update { it.copy(crossfeedEnabled = enabled) }
        pushDspSettings()
        viewModelScope.launch {
            runCatching { context.dataStore.edit { it[CrossfeedEnabledKey] = enabled } }
        }
    }

    fun setPowerampProcessingEnabled(enabled: Boolean) {
        _state.update { it.copy(powerampProcessing = enabled) }
        pushDspSettings()
        viewModelScope.launch {
            runCatching { context.dataStore.edit { it[PowerampDspEnabledKey] = enabled } }
        }
    }

    private fun pushDspSettings() {
        val s = _state.value
        equalizerService.updateDspSettings(
            CustomEqualizerAudioProcessor.DspSettings(
                limiterEnabled = s.limiterEnabled,
                crossfeedEnabled = s.crossfeedEnabled,
                toneBassDb = s.toneBassDb,
                toneTrebleDb = s.toneTrebleDb,
                stereoWidth = s.stereoWidth,
                stereoBalance = s.stereoBalance,
                bitExactBypass = s.usbBitPerfectBypass,
                float32Precision = s.dspPrecision == AudioOutputEngine.DspPrecision.FLOAT32,
                powerampProcessing = s.powerampProcessing && !s.usbBitPerfectBypass,
            ),
        )
    }

    private var prefSaveJob: Job? = null

    private fun persistFloatPref(
        key: androidx.datastore.preferences.core.Preferences.Key<Float>,
        value: Float,
    ) {
        prefSaveJob?.cancel()
        prefSaveJob = viewModelScope.launch {
            delay(250L)
            runCatching { context.dataStore.edit { it[key] = value } }
        }
    }

    private var saveJob: Job? = null

    /** Pushes the current gains into the audio chain, and saves them shortly after. */
    private fun applyBandEditor() {
        val current = _state.value
        val freqs = EqPresets.frequenciesFor(current.bandCount)
        val q = EqPresets.bandQFor(current.bandCount)
        val profile = SavedEQProfile(
            id = BAND_PROFILE_ID,
            name = "",
            deviceModel = "",
            bands = freqs.mapIndexed { index, frequency ->
                ParametricEQBand(
                    frequency = frequency,
                    gain = current.bandGains.getOrElse(index) { 0.0 },
                    q = q,
                )
            },
            preamp = current.preamp,
            isCustom = false,
        )
        equalizerService.applyProfile(profile)
            .onFailure { e -> _state.update { it.copy(error = e.message) } }

        saveJob?.cancel()
        saveJob = viewModelScope.launch {
            delay(SAVE_DELAY_MS)
            eqProfileRepository.saveProfile(profile)
            eqProfileRepository.setActiveProfile(BAND_PROFILE_ID)
        }
    }

    private companion object {
        const val BAND_PROFILE_ID = "blazify_band_eq"
        const val SAVE_DELAY_MS = 400L
    }

    private fun loadProfiles() {
        viewModelScope.launch {
            eqProfileRepository.profiles.collect { _ ->
                val sortedProfiles = eqProfileRepository.getSortedProfiles()
                _state.update {
                    it.copy(profiles = sortedProfiles)
                }
            }
        }

        viewModelScope.launch {
            eqProfileRepository.activeProfile.collect { activeProfile ->
                _state.update {
                    it.copy(activeProfileId = activeProfile?.id)
                }
            }
        }
    }

    fun selectProfile(profileId: String?) {
        viewModelScope.launch {
            if (profileId == null) {
                equalizerService.disable()
                eqProfileRepository.setActiveProfile(null)
                _state.update { it.copy(eqEnabled = false) }
            } else {
                val profile = _state.value.profiles.find { it.id == profileId }
                if (profile != null) {
                    val result = equalizerService.applyProfile(profile)
                    result.onSuccess {
                        eqProfileRepository.setActiveProfile(profileId)
                        _state.update { it.copy(eqEnabled = false) }
                    }.onFailure { e ->
                        _state.update { it.copy(error = e.message ?: "Unknown error") }
                    }
                }
            }
        }
    }

    fun clearError() {
        _state.update { it.copy(error = null) }
    }

    fun deleteProfile(profileId: String) {
        viewModelScope.launch {
            eqProfileRepository.deleteProfile(profileId)
        }
    }

    fun importCustomProfile(
        fileName: String,
        inputStream: InputStream,
        onSuccess: () -> Unit,
        onError: (Exception) -> Unit,
    ) {
        viewModelScope.launch {
            try {
                val content = inputStream.bufferedReader().use { it.readText() }
                inputStream.close()

                val parametricEQ = ParametricEQParser.parseText(content)
                val validationErrors = ParametricEQParser.validate(parametricEQ)
                if (validationErrors.isNotEmpty()) {
                    onError(Exception("Invalid EQ file: ${validationErrors.first()}"))
                    return@launch
                }

                val profileName = fileName.removeSuffix(".txt")
                eqProfileRepository.importCustomProfile(profileName, parametricEQ)

                _state.update { it.copy(importStatus = "Successfully imported $profileName") }
                onSuccess()
            } catch (e: Exception) {
                onError(Exception("Failed to import EQ profile: ${e.message}"))
            }
        }
    }
}
