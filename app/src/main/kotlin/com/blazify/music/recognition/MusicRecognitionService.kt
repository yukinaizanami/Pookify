/**
 * Music Recognition Feature
 *
 * This feature is based on the original MusicRecognizer project by Aleksey Saenko.
 * Original project: https://github.com/aleksey-saenko/MusicRecognizer
 *
 * Special thanks to Aleksey Saenko for the music recognition implementation.
 */

package com.blazify.music.recognition

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import com.blazify.music.utils.SpotifyTrackCache
import com.blazify.shazamkit.Shazam
import com.blazify.shazamkit.models.RecognitionMode
import com.blazify.shazamkit.models.RecognitionResult
import com.blazify.shazamkit.models.RecognitionStatus
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Smart progressive music & rhythm recognition service:
 * - Supports both External microphone capture and Internal ("In this device") playback capture (Android 10+)
 * - Supports Music (Shazam acoustic fingerprint), Rhythm (tempo/beat analysis + smart search), or Both
 * - Fires progressive early-exit probes at ~4.5s and ~8.5s while recording continues, falling back
 *   to full 12s capture + band-pass noise-filtered retry in Both/Rhythm modes
 */
object MusicRecognitionService {

    private const val RECORDING_SAMPLE_RATE = 44100
    private const val CHANNEL_CONFIG = AudioFormat.CHANNEL_IN_MONO
    private const val AUDIO_FORMAT = AudioFormat.ENCODING_PCM_16BIT
    private const val MAX_RECORDING_MS = 12_000L
    private const val STAGE_1_MS = 4_500L
    private const val STAGE_2_MS = 8_500L
    private const val SILENCE_PEAK_THRESHOLD = 20
    private const val TAG = "MusicRecognitionService"

    private val _recognitionStatus = MutableStateFlow<RecognitionStatus>(RecognitionStatus.Ready)
    val recognitionStatus: StateFlow<RecognitionStatus> = _recognitionStatus.asStateFlow()

    var resultSavedExternally: Boolean = false
    private val cancelled = AtomicBoolean(false)

    fun hasRecordPermission(context: Context): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    @SuppressLint("MissingPermission")
    suspend fun recognize(
        context: Context,
        mode: RecognitionMode = RecognitionMode.BOTH,
    ): RecognitionStatus = withContext(Dispatchers.IO) {
        if (!hasRecordPermission(context)) {
            Timber.tag(TAG).w("Microphone permission not granted, aborting recognition")
            return@withContext RecognitionStatus.Error("Microphone permission not granted")
        }

        val minBuf = AudioRecord.getMinBufferSize(RECORDING_SAMPLE_RATE, CHANNEL_CONFIG, AUDIO_FORMAT)
        val bufferSize = (if (minBuf > 0) minBuf * 2 else 8192).coerceAtLeast(8192)
        val audioRecord = createBestAudioRecord(bufferSize)
        if (audioRecord.state != AudioRecord.STATE_INITIALIZED) {
            runCatching { audioRecord.release() }
            Timber.tag(TAG).e("AudioRecord failed to initialize (state=%d)", audioRecord.state)
            _recognitionStatus.value = RecognitionStatus.Error("Microphone failed to initialize")
            return@withContext _recognitionStatus.value
        }

        runCaptureAndRecognize(context, audioRecord, bufferSize, mode)
    }

    @SuppressLint("MissingPermission")
    @RequiresApi(Build.VERSION_CODES.Q)
    suspend fun recognizeDeviceAudio(
        context: Context,
        mediaProjection: MediaProjection,
        mode: RecognitionMode = RecognitionMode.BOTH,
    ): RecognitionStatus = withContext(Dispatchers.IO) {
        if (!hasRecordPermission(context)) {
            runCatching { mediaProjection.stop() }
            return@withContext RecognitionStatus.Error("Audio permission is required for device capture")
        }

        val minBuf = AudioRecord.getMinBufferSize(RECORDING_SAMPLE_RATE, CHANNEL_CONFIG, AUDIO_FORMAT)
        val bufferSize = (if (minBuf > 0) minBuf * 2 else 8192).coerceAtLeast(8192)

        val audioRecord = runCatching {
            val config = AudioPlaybackCaptureConfiguration.Builder(mediaProjection)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                .build()
            val format = AudioFormat.Builder()
                .setEncoding(AUDIO_FORMAT)
                .setSampleRate(RECORDING_SAMPLE_RATE)
                .setChannelMask(CHANNEL_CONFIG)
                .build()
            AudioRecord.Builder()
                .setAudioPlaybackCaptureConfig(config)
                .setAudioFormat(format)
                .setBufferSizeInBytes(bufferSize)
                .build()
        }.getOrElse { err ->
            runCatching { mediaProjection.stop() }
            Timber.tag(TAG).e(err, "Failed to create internal audio capture")
            _recognitionStatus.value = RecognitionStatus.Error("Couldn't start device audio capture: ${err.message}")
            return@withContext _recognitionStatus.value
        }

        if (audioRecord.state != AudioRecord.STATE_INITIALIZED) {
            runCatching { audioRecord.release() }
            runCatching { mediaProjection.stop() }
            _recognitionStatus.value = RecognitionStatus.Error("Device audio capture failed to initialize")
            return@withContext _recognitionStatus.value
        }

        try {
            runCaptureAndRecognize(context, audioRecord, bufferSize, mode)
        } finally {
            runCatching { mediaProjection.stop() }
        }
    }

    private suspend fun runCaptureAndRecognize(
        context: Context,
        audioRecord: AudioRecord,
        bufferSize: Int,
        mode: RecognitionMode,
    ): RecognitionStatus = withContext(Dispatchers.IO) {
        cancelled.set(false)
        _recognitionStatus.value = RecognitionStatus.Listening
        Timber.tag(TAG).d("Starting smart progressive recognition (mode=%s)", mode)

        try {
            val captured = ByteArrayOutputStream(RECORDING_SAMPLE_RATE * 2 * 12)
            val chunk = ByteArray(bufferSize)
            var earlyResult: RecognitionResult? = null
            var lastFailure: Throwable? = null
            var activeProbe: Deferred<Result<RecognitionResult>>? = null
            var stage1Sent = false
            var stage2Sent = false

            coroutineScope {
                val startTime = System.currentTimeMillis()
                try {
                    audioRecord.startRecording()

                    while (isActive && !cancelled.get()) {
                        val elapsed = System.currentTimeMillis() - startTime
                        if (elapsed >= MAX_RECORDING_MS) break

                        val read = audioRecord.read(chunk, 0, chunk.size)
                        if (read > 0) {
                            captured.write(chunk, 0, read)
                        } else if (read < 0) {
                            Timber.tag(TAG).w("AudioRecord.read returned error %d", read)
                            if (captured.size() == 0) break
                        }

                        val probe = activeProbe
                        if (probe != null && probe.isCompleted) {
                            activeProbe = null
                            probe.await().fold(
                                onSuccess = { earlyResult = it },
                                onFailure = { lastFailure = it },
                            )
                            if (earlyResult != null) break
                        }

                        if (activeProbe == null) {
                            if (!stage1Sent && elapsed >= STAGE_1_MS) {
                                stage1Sent = true
                                val snapshot = captured.toByteArray()
                                val (_, peak) = AudioResampler.computeRmsAndPeak(snapshot)
                                if (peak >= SILENCE_PEAK_THRESHOLD) {
                                    activeProbe = async(Dispatchers.Default) { querySnapshot(snapshot, bandPass = false) }
                                }
                            } else if (!stage2Sent && elapsed >= STAGE_2_MS) {
                                stage2Sent = true
                                val snapshot = captured.toByteArray()
                                val (_, peak) = AudioResampler.computeRmsAndPeak(snapshot)
                                if (peak >= SILENCE_PEAK_THRESHOLD) {
                                    activeProbe = async(Dispatchers.Default) { querySnapshot(snapshot, bandPass = false) }
                                }
                            }
                        }
                    }
                } finally {
                    runCatching { audioRecord.stop() }
                    runCatching { audioRecord.release() }
                }

                val pending = activeProbe
                if (earlyResult == null && pending != null && !cancelled.get()) {
                    _recognitionStatus.value = RecognitionStatus.Processing
                    pending.await().fold(
                        onSuccess = { earlyResult = it },
                        onFailure = { lastFailure = it },
                    )
                }

                if (cancelled.get()) {
                    activeProbe?.cancel()
                    return@coroutineScope
                }

                val fullPcm = captured.toByteArray()
                if (earlyResult == null && isActive && !cancelled.get()) {
                    val (_, fullPeak) = AudioResampler.computeRmsAndPeak(fullPcm)
                    if (fullPeak < SILENCE_PEAK_THRESHOLD) {
                        _recognitionStatus.value = RecognitionStatus.NoMatch(
                            "No sound detected. Move closer to the audio or check volume and try again.",
                        )
                        return@coroutineScope
                    }
                    _recognitionStatus.value = RecognitionStatus.Processing
                    querySnapshot(fullPcm, bandPass = false).fold(
                        onSuccess = { earlyResult = it },
                        onFailure = { lastFailure = it },
                    )
                }

                // Smart fallback: in BOTH or RHYTHM mode, retry with band-pass noise filtering (200Hz-5.5kHz)
                if (earlyResult == null && isActive && !cancelled.get() && mode != RecognitionMode.MUSIC) {
                    querySnapshot(fullPcm, bandPass = true).fold(
                        onSuccess = { earlyResult = it },
                        onFailure = { lastFailure = it },
                    )
                }

                if (cancelled.get()) return@coroutineScope

                val winner = earlyResult
                if (winner != null) {
                    Timber.tag(TAG).i("Recognition hit: '%s' by %s", winner.title, winner.artist)
                    cacheRecognizedSpotifyMetadata(context, winner)
                    _recognitionStatus.value = RecognitionStatus.Success(winner)
                } else {
                    val rhythm = if (mode != RecognitionMode.MUSIC) {
                        val pcm16k = AudioResampler.resampleAndCondition16kMono(
                            rawPcm16Le = fullPcm,
                            inputSampleRateHz = RECORDING_SAMPLE_RATE,
                            outputSampleRateHz = VibraSignature.REQUIRED_SAMPLE_RATE,
                        )
                        RhythmAnalyzer.analyze(pcm16k)
                    } else {
                        null
                    }

                    if (rhythm != null) {
                        Timber.tag(TAG).i("Rhythm detected: %d BPM (%s)", rhythm.bpm, rhythm.energyLabel)
                        _recognitionStatus.value = RecognitionStatus.RhythmDetected(
                            bpm = rhythm.bpm,
                            energyLabel = rhythm.energyLabel,
                            suggestedQuery = rhythm.suggestedQuery,
                        )
                    } else {
                        val msg = lastFailure?.message ?: "Unknown error"
                        _recognitionStatus.value = if (msg.contains("No match", ignoreCase = true)) {
                            RecognitionStatus.NoMatch("No matches found. Try again with clearer audio.")
                        } else {
                            RecognitionStatus.Error(msg)
                        }
                    }
                }
            }

            _recognitionStatus.value
        } catch (e: Exception) {
            Timber.tag(TAG).e(e, "Recognition failed with exception")
            _recognitionStatus.value = RecognitionStatus.Error(e.message ?: "Recognition failed")
            _recognitionStatus.value
        }
    }

    private suspend fun querySnapshot(
        rawPcm44k: ByteArray,
        bandPass: Boolean,
    ): Result<RecognitionResult> {
        var pcm16k = AudioResampler.resampleAndCondition16kMono(
            rawPcm16Le = rawPcm44k,
            inputSampleRateHz = RECORDING_SAMPLE_RATE,
            outputSampleRateHz = VibraSignature.REQUIRED_SAMPLE_RATE,
        )
        if (pcm16k.size < 2) {
            return Result.failure(IllegalStateException("Insufficient audio"))
        }
        if (bandPass) {
            pcm16k = AudioResampler.applyMusicBandPass16k(pcm16k)
        }
        val signature = VibraSignature.fromI16(pcm16k)
        val durationMs = (pcm16k.size / 2) * 1000L / VibraSignature.REQUIRED_SAMPLE_RATE
        return Shazam.recognize(signature, durationMs)
    }

    @SuppressLint("MissingPermission")
    private fun createBestAudioRecord(bufferSize: Int): AudioRecord {
        val mic = runCatching {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                RECORDING_SAMPLE_RATE,
                CHANNEL_CONFIG,
                AUDIO_FORMAT,
                bufferSize,
            )
        }.getOrNull()
        if (mic != null && mic.state == AudioRecord.STATE_INITIALIZED) {
            return mic
        }
        mic?.release()
        return AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            RECORDING_SAMPLE_RATE,
            CHANNEL_CONFIG,
            AUDIO_FORMAT,
            bufferSize,
        )
    }

    private fun cacheRecognizedSpotifyMetadata(context: Context, result: RecognitionResult) {
        val spId = result.spotifyUrl?.let { SpotifyTrackCache.parseTrackId(it) }.orEmpty()
        if (spId.isNotBlank()) {
            val key = result.youtubeVideoId?.takeIf { it.isNotBlank() } ?: "SHAZAM_${result.trackId}"
            SpotifyTrackCache.init(context)
            SpotifyTrackCache.put(
                songId = key,
                spotifyId = spId,
                spotifyName = result.title,
                artists = result.artist,
            )
        }
    }

    fun reset() {
        Timber.tag(TAG).d("Recognition state reset")
        cancelled.set(true)
        _recognitionStatus.value = RecognitionStatus.Ready
        resultSavedExternally = false
    }
}
