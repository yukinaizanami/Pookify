package com.blazify.music.eq

import android.content.Context
import android.media.AudioAttributes as AndroidAudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioMixerAttributes
import android.media.AudioTrack
import android.os.Build
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.DefaultAudioTrackBufferSizeProvider
import timber.log.Timber

/**
 * Poweramp-style audio output & hardware USB DAC engine:
 * - Output path selection: Auto, AAudio / Hi-Res Fast Path, USB DAC Hardware Direct,
 *   AudioTrack Hi-Res, and OpenSL-style 16-bit Compatibility
 * - Android 14+ (API 34+) AudioMixerAttributes USB DAC bit-perfect & rate/format negotiation
 * - Configurable AudioTrack PCM buffer size (20 ms .. 250 ms)
 * - Live AudioDeviceInfo inspection for connected USB DACs, wired headsets, and BT routes
 */
object AudioOutputEngine {
    private const val TAG = "AudioOutputEngine"

    enum class OutputMode(val id: String, val label: String, val subtitle: String) {
        AUTO(
            id = "auto",
            label = "Auto (Smart Hi-Res)",
            subtitle = "32-bit float AudioTrack + automatic USB DAC handoff",
        ),
        AAUDIO_HIRES(
            id = "aaudio_hires",
            label = "AAudio / Hi-Res Fast Path",
            subtitle = "Low-latency AudioTrack HAL path with 24-bit/32-bit float PCM",
        ),
        USB_DAC_DIRECT(
            id = "usb_dac_direct",
            label = "USB DAC Hardware Direct",
            subtitle = "Android 14+ direct mixer / bit-perfect routing to USB DAC",
        ),
        AUDIOTRACK_HIRES(
            id = "audiotrack_hires",
            label = "AudioTrack Hi-Res",
            subtitle = "High-resolution 24-bit / 32-bit float PCM via system mixer",
        ),
        COMPAT_16BIT(
            id = "compat_16bit",
            label = "OpenSL-Style 16-bit Compat",
            subtitle = "Standard 16-bit PCM with steady buffer for legacy/BT devices",
        ),
        ;

        companion object {
            fun fromId(id: String?): OutputMode =
                entries.firstOrNull { it.id == id?.trim()?.lowercase() } ?: AUTO
        }
    }

    enum class DspPrecision(val id: String, val label: String) {
        FLOAT64("float64", "64-bit Studio Double"),
        FLOAT32("float32", "32-bit Float"),
        ;

        companion object {
            fun fromId(id: String?): DspPrecision =
                entries.firstOrNull { it.id == id?.trim()?.lowercase() } ?: FLOAT64
        }
    }

    data class OutputDeviceReport(
        val deviceName: String,
        val deviceTypeLabel: String,
        val isUsbDac: Boolean,
        val supportedSampleRates: List<Int>,
        val supportedBitDepths: List<Int>,
        val supportsBitPerfectUsb: Boolean,
        val bitPerfectActive: Boolean,
    )

    val SAMPLE_RATE_OPTIONS = listOf(0, 44100, 48000, 88200, 96000, 176400, 192000)
    val BIT_DEPTH_OPTIONS = listOf(0, 16, 24, 32)
    val BUFFER_MS_OPTIONS = listOf(20, 40, 80, 150, 250)

    fun formatSampleRateLabel(hz: Int): String = when (hz) {
        0 -> "Auto (Follow Track)"
        44100 -> "44.1 kHz"
        48000 -> "48 kHz"
        88200 -> "88.2 kHz"
        96000 -> "96 kHz"
        176400 -> "176.4 kHz"
        192000 -> "192 kHz"
        else -> "${hz / 1000.0} kHz"
    }

    fun formatBitDepthLabel(bits: Int): String = when (bits) {
        0 -> "Auto (Track / Float)"
        16 -> "16-bit PCM"
        24 -> "24-bit PCM"
        32 -> "32-bit PCM / Float"
        else -> "$bits-bit"
    }

    fun shouldEnableFloatOutput(mode: OutputMode, targetBitDepth: Int, hiResFloatPref: Boolean): Boolean {
        if (mode == OutputMode.COMPAT_16BIT || targetBitDepth == 16) return false
        if (mode == OutputMode.AAUDIO_HIRES || mode == OutputMode.AUDIOTRACK_HIRES || targetBitDepth >= 24) {
            return true
        }
        return hiResFloatPref
    }

    fun findUsbDacDevice(context: Context): AudioDeviceInfo? {
        val manager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return null
        val outputs = manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        return outputs.firstOrNull { dev ->
            dev.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
                dev.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                dev.type == AudioDeviceInfo.TYPE_USB_ACCESSORY
        }
    }

    private fun pickPrimaryOutputDevice(context: Context): AudioDeviceInfo? {
        val manager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return null
        val outputs = manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        return outputs.firstOrNull {
            it.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
                it.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                it.type == AudioDeviceInfo.TYPE_USB_ACCESSORY
        } ?: outputs.firstOrNull {
            it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && it.type == AudioDeviceInfo.TYPE_BLE_HEADSET) ||
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
        } ?: outputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
            ?: outputs.firstOrNull()
    }

    private fun deviceTypeLabel(type: Int): String = when (type) {
        AudioDeviceInfo.TYPE_USB_DEVICE -> "USB DAC"
        AudioDeviceInfo.TYPE_USB_HEADSET -> "USB Headset / DAC"
        AudioDeviceInfo.TYPE_USB_ACCESSORY -> "USB Audio"
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET -> "Wired 3.5mm"
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "Bluetooth A2DP"
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "Device Speaker"
        else -> "Audio Output"
    }

    private fun encodingsToBitDepths(encodings: IntArray): List<Int> {
        val bits = linkedSetOf<Int>()
        for (enc in encodings) {
            when (enc) {
                AudioFormat.ENCODING_PCM_16BIT -> bits += 16
                AudioFormat.ENCODING_PCM_24BIT_PACKED -> bits += 24
                AudioFormat.ENCODING_PCM_32BIT, AudioFormat.ENCODING_PCM_FLOAT -> bits += 32
            }
        }
        if (bits.isEmpty()) bits += 16
        return bits.sorted()
    }

    fun inspectActiveOutput(context: Context): OutputDeviceReport {
        val manager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val device = pickPrimaryOutputDevice(context)
        if (device == null) {
            return OutputDeviceReport(
                deviceName = "Default Audio Sink",
                deviceTypeLabel = "System Output",
                isUsbDac = false,
                supportedSampleRates = listOf(44100, 48000),
                supportedBitDepths = listOf(16),
                supportsBitPerfectUsb = false,
                bitPerfectActive = false,
            )
        }
        val isUsb = device.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
            device.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
            device.type == AudioDeviceInfo.TYPE_USB_ACCESSORY
        val rates = device.sampleRates.filter { it > 0 }.distinct().sorted().ifEmpty { listOf(44100, 48000) }
        val depths = encodingsToBitDepths(device.encodings)

        var supportsBitPerfect = false
        var bitPerfectActive = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && manager != null && isUsb) {
            runCatching {
                val supported = manager.getSupportedMixerAttributes(device)
                supportsBitPerfect = supported.any {
                    it.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT
                }
                val mediaAttrs = AndroidAudioAttributes.Builder()
                    .setUsage(AndroidAudioAttributes.USAGE_MEDIA)
                    .setContentType(AndroidAudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
                val preferred = manager.getPreferredMixerAttributes(mediaAttrs, device)
                bitPerfectActive = preferred?.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT
            }
        }

        return OutputDeviceReport(
            deviceName = device.productName?.toString()?.takeIf { it.isNotBlank() } ?: "Audio Device",
            deviceTypeLabel = deviceTypeLabel(device.type),
            isUsbDac = isUsb,
            supportedSampleRates = rates,
            supportedBitDepths = depths,
            supportsBitPerfectUsb = supportsBitPerfect,
            bitPerfectActive = bitPerfectActive,
        )
    }

    /**
     * Configures Android 14+ (API 34+) preferred mixer attributes on a connected USB DAC
     * to request bit-perfect or native sample-rate / bit-depth routing.
     */
    fun applyUsbDacPreferences(
        context: Context,
        mode: OutputMode,
        targetSampleRateHz: Int,
        targetBitDepth: Int,
        bitPerfectBypass: Boolean,
    ): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return false
        val manager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
        val usb = findUsbDacDevice(context) ?: return false
        val mediaAttrs = AndroidAudioAttributes.Builder()
            .setUsage(AndroidAudioAttributes.USAGE_MEDIA)
            .setContentType(AndroidAudioAttributes.CONTENT_TYPE_MUSIC)
            .build()

        val wantDirect = mode == OutputMode.USB_DAC_DIRECT || (mode == OutputMode.AUTO && bitPerfectBypass)
        if (!wantDirect) {
            runCatching { manager.clearPreferredMixerAttributes(mediaAttrs, usb) }
            return false
        }

        return runCatching {
            val supported = manager.getSupportedMixerAttributes(usb)
            if (supported.isEmpty()) return@runCatching false

            val candidates = if (bitPerfectBypass) {
                supported.filter { it.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT }
                    .ifEmpty { supported }
            } else {
                supported
            }

            val chosen = candidates.maxByOrNull { attrs ->
                var score = 0
                val fmt = attrs.format
                if (bitPerfectBypass && attrs.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT) {
                    score += 10_000
                }
                if (targetSampleRateHz > 0 && fmt.sampleRate == targetSampleRateHz) {
                    score += 1_000
                } else if (targetSampleRateHz == 0) {
                    score += fmt.sampleRate / 1000
                }
                val bits = when (fmt.encoding) {
                    AudioFormat.ENCODING_PCM_32BIT, AudioFormat.ENCODING_PCM_FLOAT -> 32
                    AudioFormat.ENCODING_PCM_24BIT_PACKED -> 24
                    else -> 16
                }
                if (targetBitDepth > 0 && bits == targetBitDepth) {
                    score += 500
                } else if (targetBitDepth == 0) {
                    score += bits
                }
                score
            } ?: return@runCatching false

            val ok = manager.setPreferredMixerAttributes(mediaAttrs, usb, chosen)
            Timber.tag(TAG).i(
                "applyUsbDacPreferences: ok=%s behavior=%d rate=%d enc=%d",
                ok,
                chosen.mixerBehavior,
                chosen.format.sampleRate,
                chosen.format.encoding,
            )
            ok
        }.getOrDefault(false)
    }

    @OptIn(UnstableApi::class)
    fun bufferSizeProvider(bufferMs: Int): DefaultAudioSink.AudioTrackBufferSizeProvider {
        val clamped = bufferMs.coerceIn(20, 250)
        val minUs = clamped * 1_000
        val maxUs = (clamped * 3).coerceAtLeast(80) * 1_000
        val mult = when {
            clamped <= 40 -> 1
            clamped <= 80 -> 2
            else -> 4
        }
        return DefaultAudioTrackBufferSizeProvider.Builder()
            .setMinPcmBufferDurationUs(minUs)
            .setMaxPcmBufferDurationUs(maxUs)
            .setPcmBufferMultiplicationFactor(mult)
            .build()
    }

    @OptIn(UnstableApi::class)
    fun createAudioTrackProvider(
        mode: OutputMode,
    ): DefaultAudioSink.AudioTrackProvider = DefaultAudioSink.AudioTrackProvider { config, audioAttributes, audioSessionId, context ->
        val usbDevice = if (mode == OutputMode.USB_DAC_DIRECT && context != null) findUsbDacDevice(context) else null
        val wantLowLatency = mode == OutputMode.AAUDIO_HIRES || mode == OutputMode.USB_DAC_DIRECT

        if (wantLowLatency && !config.tunneling && !config.offload) {
            val built = runCatching {
                val format = AudioFormat.Builder()
                    .setSampleRate(config.sampleRate)
                    .setChannelMask(config.channelConfig)
                    .setEncoding(config.encoding)
                    .build()
                val track = AudioTrack.Builder()
                    .setAudioAttributes(audioAttributes.platformAudioAttributes)
                    .setAudioFormat(format)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .setBufferSizeInBytes(config.bufferSize)
                    .setSessionId(if (audioSessionId != C.AUDIO_SESSION_ID_UNSET) audioSessionId else AudioManager.AUDIO_SESSION_ID_GENERATE)
                    .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                    .build()
                if (usbDevice != null) {
                    track.setPreferredDevice(usbDevice)
                }
                track
            }.onFailure {
                Timber.tag(TAG).w(it, "Low-latency AudioTrack build failed, falling back to DEFAULT")
            }.getOrNull()

            if (built != null && built.state == AudioTrack.STATE_INITIALIZED) {
                return@AudioTrackProvider built
            }
            runCatching { built?.release() }
        }

        DefaultAudioSink.AudioTrackProvider.DEFAULT
            .getAudioTrack(config, audioAttributes, audioSessionId, context)
            .also { track ->
                if (usbDevice != null) {
                    runCatching { track.setPreferredDevice(usbDevice) }
                }
            }
    }
}
