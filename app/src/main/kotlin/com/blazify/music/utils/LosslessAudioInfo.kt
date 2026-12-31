package com.blazify.music.utils

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * Inspects legal local lossless audio files (FLAC, ALAC, WAV, AIFF) stored on
 * the device and provides a directory of legitimate DRM-free FLAC stores and
 * open-license libraries. No DRM bypass or unauthorized downloads.
 */
object LosslessAudioInfo {
    data class Spec(
        val codec: String,
        val sampleRateHz: Int?,
        val bitDepth: Int?,
        val channels: Int?,
        val bitrateKbps: Int?,
    ) {
        val badge: String
            get() = buildList {
                add(codec)
                if (bitDepth != null && bitDepth > 0) add("$bitDepth-bit")
                if (sampleRateHz != null && sampleRateHz > 0) {
                    val khz = sampleRateHz / 1000.0
                    val text = if (khz % 1.0 == 0.0) "${khz.toInt()} kHz" else String.format("%.1f kHz", khz)
                    add(text)
                }
            }.joinToString(" • ")
    }

    data class LegalSource(
        val name: String,
        val description: String,
        val url: String,
    )

    val LEGAL_FLAC_SOURCES = listOf(
        LegalSource("Bandcamp", "DRM-free FLAC purchases straight from artists", "https://bandcamp.com"),
        LegalSource("Qobuz Download Store", "Hi-Res & CD-quality purchased FLAC downloads", "https://www.qobuz.com/shop"),
        LegalSource("7digital", "CD-quality & Hi-Res FLAC digital store", "https://www.7digital.com"),
        LegalSource("HDtracks", "Audiophile 24-bit FLAC albums you own", "https://www.hdtracks.com"),
        LegalSource("Internet Archive", "Public-domain & Creative Commons FLAC recordings", "https://archive.org/details/audio"),
        LegalSource("Free Music Archive", "Legal indie & CC-licensed music library", "https://freemusicarchive.org"),
    )

    private val LOSSLESS_EXTENSIONS = setOf("flac", "wav", "alac", "aiff", "aif")
    private val LOSSLESS_MIMES = listOf("flac", "alac", "wav", "x-wav", "aiff", "x-aiff")
    private val specCache = ConcurrentHashMap<String, Spec>()
    private const val MAX_SPEC_CACHE = 256

    fun isLossless(mime: String?, pathOrName: String?): Boolean {
        val m = mime?.lowercase().orEmpty()
        if (LOSSLESS_MIMES.any { m.contains(it) }) return true
        val ext = pathOrName?.substringAfterLast('.', "")?.lowercase().orEmpty()
        return ext in LOSSLESS_EXTENSIONS
    }

    fun countLocalLosslessFiles(context: Context): Int {
        if (!LocalMusic.hasPermission(context)) return 0
        var count = 0
        runCatching {
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.Audio.Media.MIME_TYPE, MediaStore.Audio.Media.DATA),
                "${MediaStore.Audio.Media.IS_MUSIC} != 0",
                null,
                null,
            )?.use { cursor ->
                val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.MIME_TYPE)
                val pathCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)
                while (cursor.moveToNext()) {
                    if (isLossless(cursor.getString(mimeCol), cursor.getString(pathCol))) {
                        count++
                    }
                }
            }
        }
        return count
    }

    suspend fun inspect(context: Context, uri: Uri): Spec? = withContext(Dispatchers.IO) {
        val key = uri.toString()
        specCache[key]?.let { return@withContext it }
        runCatching {
            val extractor = MediaExtractor()
            try {
                extractor.setDataSource(context, uri, null)
                for (i in 0 until extractor.trackCount) {
                    val format = extractor.getTrackFormat(i)
                    val mime = format.getString(MediaFormat.KEY_MIME)?.lowercase().orEmpty()
                    if (!mime.startsWith("audio/")) continue
                    val codec = when {
                        mime.contains("flac") -> "FLAC"
                        mime.contains("alac") -> "ALAC"
                        mime.contains("raw") -> "WAV/PCM"
                        else -> mime.substringAfter("/").uppercase()
                    }
                    val sampleRate = format.optInt(MediaFormat.KEY_SAMPLE_RATE)
                    val channels = format.optInt(MediaFormat.KEY_CHANNEL_COUNT)
                    val rawBitrateBps = format.optInt(MediaFormat.KEY_BIT_RATE)
                    val bitrate = rawBitrateBps?.div(1000)
                    val parsedBitDepth = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                        when (format.optInt(MediaFormat.KEY_PCM_ENCODING)) {
                            android.media.AudioFormat.ENCODING_PCM_16BIT -> 16
                            android.media.AudioFormat.ENCODING_PCM_24BIT_PACKED -> 24
                            android.media.AudioFormat.ENCODING_PCM_32BIT -> 32
                            android.media.AudioFormat.ENCODING_PCM_FLOAT -> 32
                            android.media.AudioFormat.ENCODING_PCM_8BIT -> 8
                            else -> null
                        }
                    } else null
                    val bitDepth = parsedBitDepth ?: inferLosslessBitDepth(
                        codec = codec,
                        sampleRateHz = sampleRate,
                        channels = channels,
                        rawBitrateBps = rawBitrateBps,
                    )
                    val spec = Spec(codec, sampleRate, bitDepth, channels, bitrate)
                    if (specCache.size >= MAX_SPEC_CACHE) {
                        specCache.keys.firstOrNull()?.let { specCache.remove(it) }
                    }
                    specCache[key] = spec
                    return@runCatching spec
                }
                null
            } finally {
                extractor.release()
            }
        }.getOrNull()
    }

    private fun inferLosslessBitDepth(
        codec: String,
        sampleRateHz: Int?,
        channels: Int?,
        rawBitrateBps: Int?,
    ): Int? {
        if (sampleRateHz == null || channels == null || rawBitrateBps == null) return null
        if (sampleRateHz <= 0 || channels <= 0 || rawBitrateBps <= 0) return null
        val bitsPerSample = rawBitrateBps.toDouble() / (sampleRateHz.toDouble() * channels.toDouble())
        return when (codec) {
            "WAV/PCM" -> when {
                bitsPerSample >= 28.0 -> 32
                bitsPerSample >= 20.0 -> 24
                bitsPerSample >= 12.0 -> 16
                else -> null
            }
            "FLAC", "ALAC" -> if (bitsPerSample > 16.5) 24 else null
            else -> null
        }
    }

    private fun MediaFormat.optInt(key: String): Int? =
        if (containsKey(key)) getInteger(key) else null
}
