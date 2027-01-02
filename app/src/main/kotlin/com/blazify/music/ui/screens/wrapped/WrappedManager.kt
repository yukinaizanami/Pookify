/**
 * Pookify Project (C) 2026
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See NOTICE for contributors
 */

package com.blazify.music.ui.screens.wrapped

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.blazify.innertube.YouTube
import com.blazify.innertube.models.AccountInfo
import com.blazify.music.MainActivity
import com.blazify.music.R
import com.blazify.music.constants.ArtistSongSortType
import com.blazify.music.db.DatabaseDao
import com.blazify.music.db.entities.Artist
import com.blazify.music.db.entities.PlaylistEntity
import com.blazify.music.db.entities.SongWithStats
import com.blazify.music.db.entities.WrappedResultEntity
import com.blazify.music.ui.screens.wrapped.components.WrappedCover
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import timber.log.Timber
import java.io.File
import java.io.FileOutputStream
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID

sealed class PlaylistCreationState {
    object Idle : PlaylistCreationState()
    object Creating : PlaylistCreationState()
    object Success : PlaylistCreationState()
}

data class WrappedHistoryYearItem(
    val year: Int,
    val hasData: Boolean,
    val isLocked: Boolean,
    val isFullWrapped: Boolean,
    val totalMinutes: Long,
    val topArtistName: String,
    val topArtistThumb: String,
    val topSongName: String,
    val soundStatus: String,
)

class WrappedManager(
    private val databaseDao: DatabaseDao,
    private val context: Context,
) {
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private val counting = Mutex()

    private val _state = MutableStateFlow(WrappedState())
    val state = _state.asStateFlow()

    private val _autoStatus = MutableStateFlow(WrappedAutoStatus())
    val autoStatus = _autoStatus.asStateFlow()

    private val _historyItems = MutableStateFlow<List<WrappedHistoryYearItem>>(emptyList())
    val historyItems = _historyItems.asStateFlow()

    @Volatile
    private var simulatedDec1Year: Int? = null

    private val json = Json { ignoreUnknownKeys = true }

    @Serializable
    private data class SavedSongEntry(
        val id: String,
        val title: String,
        val playCount: Int,
        val timeListened: Long,
    )

    @Serializable
    private data class SavedArtistEntry(
        val id: String,
        val name: String,
        val thumb: String,
        val timeListened: Long,
    )

    /**
     * Runs on every app open and daily check.
     * Automatically tracks Jan 1 - Nov 15, shows teaser Nov 16 - Nov 30,
     * auto-generates on/after Dec 1, and locks previous years on Jan 1.
     */
    suspend fun checkWrappedStatus(today: LocalDate = WrappedConstants.localToday()): WrappedAutoStatus =
        counting.withLock {
            val currentYear = WrappedConstants.year(today)
            withContext(Dispatchers.IO) {
                runCatching { databaseDao.lockWrappedYearsBefore(currentYear) }
            }

            val simulated = simulatedDec1Year == currentYear
            val naturalPhase = WrappedConstants.phase(today)

            val trackStart = WrappedConstants.trackingStart(currentYear)
            val trackEnd = if (simulated) WrappedConstants.end(currentYear) else WrappedConstants.trackingEnd(currentYear)

            val uniqueSongs = withContext(Dispatchers.IO) {
                databaseDao.getUniqueSongCountInRange(trackStart, trackEnd).first()
            }
            val uniqueArtists = withContext(Dispatchers.IO) {
                databaseDao.getUniqueArtistCountInRange(trackStart, trackEnd).first()
            }
            val totalMinutes = withContext(Dispatchers.IO) {
                (databaseDao.getTotalPlayTimeInRange(trackStart, trackEnd).first() ?: 0L) / 1000L / 60L
            }

            val resultStatus = when {
                !simulated && naturalPhase == WrappedPhase.BUILDING -> {
                    WrappedAutoStatus(
                        year = currentYear,
                        phase = WrappedPhase.BUILDING,
                        songsListened = uniqueSongs,
                        targetSongs = WrappedConstants.MIN_UNIQUE_SONGS,
                        uniqueArtistsCount = uniqueArtists,
                        totalMinutesSoFar = totalMinutes,
                        isGenerated = false,
                        isFullWrapped = false,
                    )
                }

                !simulated && naturalPhase == WrappedPhase.COOKING -> {
                    WrappedAutoStatus(
                        year = currentYear,
                        phase = WrappedPhase.COOKING,
                        songsListened = uniqueSongs,
                        targetSongs = WrappedConstants.MIN_UNIQUE_SONGS,
                        uniqueArtistsCount = uniqueArtists,
                        totalMinutesSoFar = totalMinutes,
                        isGenerated = false,
                        isFullWrapped = false,
                    )
                }

                else -> {
                    val existing = withContext(Dispatchers.IO) {
                        databaseDao.wrappedResult(currentYear).first()
                    }
                    if (existing == null || (simulated && !existing.isFullWrapped && uniqueSongs >= WrappedConstants.MIN_UNIQUE_SONGS)) {
                        generateWrappedLocked(
                            year = currentYear,
                            includePostCutoff = simulated,
                            notifyUser = true,
                        )
                    } else {
                        if (!_state.value.isDataReady || _state.value.year != currentYear) {
                            count(currentYear, again = true, includePostCutoff = simulated)
                        }
                    }

                    val latest = withContext(Dispatchers.IO) {
                        databaseDao.wrappedResult(currentYear).first()
                    }
                    val eligible = (latest?.isFullWrapped == true) &&
                        uniqueSongs >= WrappedConstants.MIN_UNIQUE_SONGS &&
                        uniqueArtists >= WrappedConstants.MIN_UNIQUE_ARTISTS

                    val top3 = if (!eligible) {
                        withContext(Dispatchers.IO) {
                            databaseDao.mostPlayedSongsByCountInRange(trackStart, limit = 3, toTimeStamp = trackEnd).first()
                        }
                    } else {
                        emptyList()
                    }

                    WrappedAutoStatus(
                        year = currentYear,
                        phase = if (eligible) WrappedPhase.READY else WrappedPhase.INSUFFICIENT_DATA,
                        songsListened = uniqueSongs,
                        targetSongs = WrappedConstants.MIN_UNIQUE_SONGS,
                        uniqueArtistsCount = uniqueArtists,
                        totalMinutesSoFar = latest?.totalMinutes ?: totalMinutes,
                        isGenerated = latest != null,
                        isFullWrapped = eligible,
                        isSimulated = simulated,
                        top3Fallback = top3,
                    )
                }
            }

            _autoStatus.value = resultStatus
            refreshHistorySummary(currentYear)
            resultStatus
        }

    /**
     * Generates Wrapped for [year], saves to `wrapped_results`, auto-creates non-duplicate
     * `"Your Top Songs {year}"` (Top 50 by play count), and handles <30 songs / <5 artists safely.
     */
    suspend fun generateWrapped(year: Int = WrappedConstants.year()): WrappedAutoStatus =
        counting.withLock {
            generateWrappedLocked(year = year, includePostCutoff = true, notifyUser = true)
            checkStatusAfterGeneration(year)
        }

    /**
     * Developer test hook: forces Dec 1 generation for currentYear right away.
     */
    suspend fun simulateDec1(): WrappedAutoStatus {
        val currentYear = WrappedConstants.year()
        simulatedDec1Year = currentYear
        counting.withLock {
            generateWrappedLocked(year = currentYear, includePostCutoff = true, notifyUser = true)
        }
        return checkWrappedStatus()
    }

    fun clearSimulation() {
        simulatedDec1Year = null
        scope.launch { checkWrappedStatus() }
    }

    private suspend fun checkStatusAfterGeneration(year: Int): WrappedAutoStatus {
        val saved = withContext(Dispatchers.IO) { databaseDao.wrappedResult(year).first() }
        val start = WrappedConstants.trackingStart(year)
        val end = WrappedConstants.end(year)
        val top3 = if (saved?.isFullWrapped != true) {
            withContext(Dispatchers.IO) {
                databaseDao.mostPlayedSongsByCountInRange(start, limit = 3, toTimeStamp = end).first()
            }
        } else {
            emptyList()
        }
        return WrappedAutoStatus(
            year = year,
            phase = if (saved?.isFullWrapped == true) WrappedPhase.READY else WrappedPhase.INSUFFICIENT_DATA,
            songsListened = saved?.uniqueSongCount ?: 0,
            uniqueArtistsCount = saved?.uniqueArtistCount ?: 0,
            totalMinutesSoFar = saved?.totalMinutes ?: 0L,
            isGenerated = saved != null,
            isFullWrapped = saved?.isFullWrapped == true,
            isSimulated = simulatedDec1Year == year,
            top3Fallback = top3,
        ).also { _autoStatus.value = it }
    }

    private suspend fun generateWrappedLocked(
        year: Int,
        includePostCutoff: Boolean,
        notifyUser: Boolean,
    ) {
        val fromTimestamp = WrappedConstants.trackingStart(year)
        val toTimestamp = if (includePostCutoff) WrappedConstants.end(year) else WrappedConstants.trackingEnd(year)
        val alreadyGenerated = withContext(Dispatchers.IO) { databaseDao.wrappedResult(year).first() != null }

        count(year = year, again = true, includePostCutoff = includePostCutoff)

        val currentState = _state.value
        val eligible = currentState.uniqueSongCount >= WrappedConstants.MIN_UNIQUE_SONGS &&
            currentState.uniqueArtistCount >= WrappedConstants.MIN_UNIQUE_ARTISTS

        val accountName = runCatching { currentState.accountInfo?.name }.getOrNull()
        val userId = accountName?.takeIf { it.isNotBlank() } ?: "local"

        val topSongsByCount = withContext(Dispatchers.IO) {
            databaseDao.mostPlayedSongsByCountInRange(
                fromTimeStamp = fromTimestamp,
                limit = WrappedConstants.TOP_PLAYLIST_LIMIT,
                toTimeStamp = toTimestamp,
            ).first()
        }
        val firstSong = withContext(Dispatchers.IO) {
            databaseDao.firstSongInRange(fromTimestamp, toTimestamp).first()
        }

        val soundStatus = computeSoundStatus(
            totalMinutes = currentState.totalMinutes,
            uniqueSongs = currentState.uniqueSongCount,
            uniqueArtists = currentState.uniqueArtistCount,
            eligible = eligible,
        )

        val encodedSongs = json.encodeToString(
            topSongsByCount.take(10).map { s ->
                SavedSongEntry(s.id, s.title, s.songCountListened, s.timeListened ?: 0L)
            },
        )
        val encodedArtists = json.encodeToString(
            currentState.topArtists.take(5).map { a ->
                SavedArtistEntry(a.id, a.artist.name, a.artist.thumbnailUrl.orEmpty(), (a.timeListened ?: 0).toLong())
            },
        )

        val topArtist = currentState.topArtists.firstOrNull()
        val entity = WrappedResultEntity(
            year = year,
            userId = userId,
            totalMinutes = currentState.totalMinutes,
            topSongs = encodedSongs,
            topArtists = encodedArtists,
            soundStatus = soundStatus,
            firstSong = firstSong?.title.orEmpty(),
            uniqueSongCount = currentState.uniqueSongCount,
            uniqueArtistCount = currentState.uniqueArtistCount,
            topSongName = topSongsByCount.firstOrNull()?.title ?: currentState.topSongs.firstOrNull()?.title.orEmpty(),
            topArtistName = topArtist?.artist?.name.orEmpty(),
            topArtistThumb = topArtist?.artist?.thumbnailUrl.orEmpty(),
            isFullWrapped = eligible,
            isLocked = year < WrappedConstants.year(),
            generatedAt = System.currentTimeMillis(),
        )

        withContext(Dispatchers.IO) {
            databaseDao.upsertWrappedResult(entity)
            if (eligible) {
                createAutoTopPlaylistIfMissing(year, topSongsByCount)
            }
        }

        if (eligible && notifyUser && !alreadyGenerated) {
            postWrappedReadyNotification(year)
        }
    }

    private suspend fun createAutoTopPlaylistIfMissing(
        year: Int,
        top50Songs: List<SongWithStats>,
    ) {
        if (top50Songs.isEmpty()) return
        val name = WrappedConstants.autoPlaylistName(year)
        val existing = databaseDao.playlistByName(name).first()
        if (existing != null) {
            _state.update { it.copy(playlistCreationState = PlaylistCreationState.Success) }
            return
        }

        val playlistId = UUID.randomUUID().toString()
        val coverPath = runCatching {
            val bitmap = WrappedCover.render(context, year)
            val file = File(context.cacheDir, "$playlistId.png")
            FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            file.toURI().toString()
        }.getOrNull()

        val newPlaylist = PlaylistEntity(
            id = playlistId,
            name = name,
            thumbnailUrl = coverPath,
            bookmarkedAt = LocalDateTime.now(),
            isEditable = true,
        )
        databaseDao.insert(newPlaylist)
        val createdPlaylist = databaseDao.playlist(playlistId).first()
        if (createdPlaylist != null) {
            databaseDao.addSongsToPlaylist(createdPlaylist, top50Songs.take(WrappedConstants.TOP_PLAYLIST_LIMIT).map { it.id to null })
            _state.update { it.copy(playlistCreationState = PlaylistCreationState.Success) }
        }
    }

    private fun computeSoundStatus(
        totalMinutes: Long,
        uniqueSongs: Int,
        uniqueArtists: Int,
        eligible: Boolean,
    ): String = when {
        !eligible -> "Not enough data"
        totalMinutes >= 20_000 -> "Sound Explorer"
        uniqueArtists >= 40 -> "Genre Voyager"
        uniqueSongs >= 150 -> "Curator"
        else -> "Loyal Listener"
    }

    private fun postWrappedReadyNotification(year: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        runCatching {
            val channelId = "pookify_wrapped"
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && nm.getNotificationChannel(channelId) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(
                        channelId,
                        "Pookify Wrapped",
                        NotificationManager.IMPORTANCE_HIGH,
                    ).apply {
                        description = "Notifies when your yearly Pookify Wrapped is ready"
                    },
                )
            }
            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            val pendingIntent = PendingIntent.getActivity(
                context,
                8800 + year,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val notification = NotificationCompat.Builder(context, channelId)
                .setSmallIcon(R.drawable.small_icon)
                .setContentTitle("Your $year Wrapped is Here!")
                .setContentText("Tap to view your top songs, artists, and minutes from $year.")
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .build()
            NotificationManagerCompat.from(context).notify(8800 + year, notification)
        }
    }

    suspend fun refreshHistorySummary(currentYear: Int = WrappedConstants.year()) {
        val list = withContext(Dispatchers.IO) {
            val savedResults = databaseDao.allWrappedResults().first().associateBy { it.year }
            val eventYears = databaseDao.distinctWrappedYears().first()
            val years = (listOf(currentYear) + eventYears + savedResults.keys)
                .filter { it > 2000 }
                .distinct()
                .sortedDescending()

            years.map { y ->
                val saved = savedResults[y]
                if (saved != null) {
                    WrappedHistoryYearItem(
                        year = y,
                        hasData = saved.totalMinutes > 0 || saved.uniqueSongCount > 0,
                        isLocked = y < currentYear || saved.isLocked,
                        isFullWrapped = saved.isFullWrapped,
                        totalMinutes = saved.totalMinutes,
                        topArtistName = saved.topArtistName,
                        topArtistThumb = saved.topArtistThumb,
                        topSongName = saved.topSongName,
                        soundStatus = saved.soundStatus,
                    )
                } else {
                    val start = WrappedConstants.trackingStart(y)
                    val end = WrappedConstants.end(y)
                    val mins = (databaseDao.getTotalPlayTimeInRange(start, end).first() ?: 0L) / 1000L / 60L
                    val topSong = databaseDao.mostPlayedSongsByCountInRange(start, limit = 1, toTimeStamp = end).first().firstOrNull()
                    val topArtist = databaseDao.mostPlayedArtists(start, toTimeStamp = end, limit = 1).first().firstOrNull()
                    WrappedHistoryYearItem(
                        year = y,
                        hasData = mins > 0 || topSong != null,
                        isLocked = y < currentYear,
                        isFullWrapped = false,
                        totalMinutes = mins,
                        topArtistName = topArtist?.artist?.name.orEmpty(),
                        topArtistThumb = topArtist?.artist?.thumbnailUrl.orEmpty(),
                        topSongName = topSong?.title.orEmpty(),
                        soundStatus = if (y == currentYear) "Tracking" else if (mins > 0) "Archive" else "No Data",
                    )
                }
            }
        }
        _historyItems.value = list
    }

    fun createPlaylist() {
        if (_state.value.playlistCreationState != PlaylistCreationState.Idle) return

        _state.update { it.copy(playlistCreationState = PlaylistCreationState.Creating) }
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val year = _state.value.year
                    val fromTimestamp = WrappedConstants.trackingStart(year)
                    val toTimestamp = WrappedConstants.end(year)
                    val allSongs = databaseDao.mostPlayedSongsByCountInRange(
                        fromTimeStamp = fromTimestamp,
                        limit = WrappedConstants.TOP_PLAYLIST_LIMIT,
                        toTimeStamp = toTimestamp,
                    ).first()
                    createAutoTopPlaylistIfMissing(year, allSongs)
                }
                _state.update { it.copy(playlistCreationState = PlaylistCreationState.Success) }
            } catch (e: Exception) {
                Timber.tag("WrappedManager").e(e, "Error saving wrapped playlist")
                _state.update { it.copy(playlistCreationState = PlaylistCreationState.Idle) }
            }
        }
    }

    private suspend fun generatePlaylistMap(targetYearForMap: Int = _state.value.year) {
        val topSongs = _state.value.topSongs
        val topArtists = _state.value.topArtists
        if (topSongs.isEmpty()) {
            Timber.tag("WrappedManager").w("Cannot generate playlist map, top songs list is empty.")
            _state.update { it.copy(trackMap = emptyMap()) }
            return
        }

        withContext(Dispatchers.IO) {
            val playlistMap = mutableMapOf<WrappedScreenType, String>()
            val introSongPool = topSongs.drop(5)
            val introSong = introSongPool.randomOrNull()?.id ?: topSongs.last().id
            playlistMap[WrappedScreenType.Welcome] = introSong
            playlistMap[WrappedScreenType.MinutesTease] = introSong
            playlistMap[WrappedScreenType.MinutesReveal] = introSong

            val topSong = topSongs.first()
            playlistMap[WrappedScreenType.TotalSongs] = topSong.id
            playlistMap[WrappedScreenType.TopSongReveal] = topSong.id
            playlistMap[WrappedScreenType.Top5Songs] = topSong.id

            val topAlbum = _state.value.topAlbum
            val albumSong = topAlbum?.let { album ->
                val albumSongs = databaseDao.albumSongs(album.id).first()
                albumSongs.randomOrNull()?.id
            } ?: topSong.id
            playlistMap[WrappedScreenType.TotalAlbums] = albumSong
            playlistMap[WrappedScreenType.TopAlbumReveal] = albumSong
            playlistMap[WrappedScreenType.Top5Albums] = albumSong

            val topArtist = topArtists.firstOrNull()
            val year = targetYearForMap
            val fromTimestamp = WrappedConstants.trackingStart(year)
            val toTimestamp = WrappedConstants.end(year)

            val artistSong = topArtist?.let { artist ->
                val artistTopSongs = databaseDao.artistSongs(
                    artistId = artist.id,
                    sortType = ArtistSongSortType.PLAY_TIME,
                    descending = true,
                    fromTimeStamp = fromTimestamp,
                    toTimeStamp = toTimestamp,
                ).first()
                if (artistTopSongs.isNotEmpty()) {
                    val artistTopSong = artistTopSongs.first()
                    if (artistTopSong.id == topSong.id) {
                        artistTopSongs.getOrNull(1)?.id ?: artistTopSongs.filter { it.id != topSong.id }.randomOrNull()?.id ?: artistTopSong.id
                    } else {
                        artistTopSong.id
                    }
                } else {
                    topSong.id
                }
            } ?: topSong.id
            playlistMap[WrappedScreenType.TotalArtists] = artistSong
            playlistMap[WrappedScreenType.TopArtistReveal] = artistSong
            playlistMap[WrappedScreenType.Top5Artists] = artistSong

            val endSongPool = topSongs.drop(2).take(3)
            val endSong = endSongPool.randomOrNull()?.id ?: topSongs.last().id
            playlistMap[WrappedScreenType.Playlist] = endSong
            playlistMap[WrappedScreenType.Conclusion] = topSong.id

            Timber.tag("WrappedManager").d("Generated Playlist Map: $playlistMap")
            _state.update { it.copy(trackMap = playlistMap) }
        }
    }

    fun switchYear(targetYear: Int) {
        if (targetYear == _state.value.year && _state.value.isDataReady) return
        scope.launch {
            prepare(targetYear = targetYear, again = true)
        }
    }

    suspend fun prepare(targetYear: Int = WrappedConstants.year(), again: Boolean = false) =
        counting.withLock { count(targetYear, again) }

    private suspend fun count(
        year: Int,
        again: Boolean,
        includePostCutoff: Boolean = true,
    ) {
        val currentState = _state.value
        if (currentState.isDataReady && currentState.year == year && !again) return
        Timber.tag("WrappedManager").d("Starting Wrapped data preparation for $year")

        val fromTimestamp = WrappedConstants.trackingStart(year)
        val toTimestamp = if (includePostCutoff) WrappedConstants.end(year) else WrappedConstants.trackingEnd(year)
        val yearChanged = currentState.year != year

        val yearsList = withContext(Dispatchers.IO) {
            val defaultYear = WrappedConstants.year()
            val eventYears = databaseDao.distinctWrappedYears().first()
            val savedYears = databaseDao.allWrappedResults().first().map { it.year }
            (listOf(defaultYear, year) + eventYears + savedYears)
                .filter { it > 2000 }
                .distinct()
                .sortedDescending()
        }

        withContext(Dispatchers.IO) {
            val accountInfoDeferred = async { YouTube.accountInfo().getOrNull() }
            val topSongsDeferred = async {
                databaseDao.mostPlayedSongsByCountInRange(
                    fromTimeStamp = fromTimestamp,
                    limit = WrappedConstants.TOP_PLAYLIST_LIMIT,
                    toTimeStamp = toTimestamp,
                ).first()
            }
            val topArtistsDeferred = async { databaseDao.mostPlayedArtists(fromTimestamp, toTimeStamp = toTimestamp, limit = 5).first() }
            val topAlbumsDeferred = async {
                databaseDao
                    .mostPlayedAlbums(fromTimestamp, toTimeStamp = toTimestamp, limit = 10)
                    .first()
                    .filterNot { com.blazify.music.utils.LocalMusic.isFolderAlbum(it.album.id, it.album.title) }
                    .take(5)
            }
            val uniqueSongCountDeferred = async { databaseDao.getUniqueSongCountInRange(fromTimestamp, toTimestamp).first() }
            val uniqueArtistCountDeferred = async { databaseDao.getUniqueArtistCountInRange(fromTimestamp, toTimestamp).first() }
            val uniqueAlbumCountDeferred = async { databaseDao.getUniqueAlbumCountInRange(fromTimestamp, toTimestamp).first() }
            val totalPlayTimeMsDeferred = async { databaseDao.getTotalPlayTimeInRange(fromTimestamp, toTimestamp).first() ?: 0L }
            val firstSongDeferred = async { databaseDao.firstSongInRange(fromTimestamp, toTimestamp).first() }
            val existingPlaylistDeferred = async { databaseDao.playlistByName(WrappedConstants.autoPlaylistName(year)).first() }

            val results = awaitAll(
                accountInfoDeferred,
                topSongsDeferred,
                topArtistsDeferred,
                topAlbumsDeferred,
                uniqueSongCountDeferred,
                uniqueArtistCountDeferred,
                uniqueAlbumCountDeferred,
                totalPlayTimeMsDeferred,
            )

            @Suppress("UNCHECKED_CAST")
            val topSongsResult = results[1] as List<SongWithStats>
            @Suppress("UNCHECKED_CAST")
            val topAlbumsResult = results[3] as List<com.blazify.music.db.entities.Album>
            @Suppress("UNCHECKED_CAST")
            val topArtistsResult = withPictures(results[2] as List<Artist>, fromTimestamp, toTimestamp)
            val totalMinutes = (results[7] as Long) / 1000L / 60L
            val uniqueSongCount = results[4] as Int
            val uniqueArtistCount = results[5] as Int
            val eligible = uniqueSongCount >= WrappedConstants.MIN_UNIQUE_SONGS &&
                uniqueArtistCount >= WrappedConstants.MIN_UNIQUE_ARTISTS
            val firstSong = firstSongDeferred.await()
            val playlistExists = existingPlaylistDeferred.await() != null

            _state.update {
                it.copy(
                    year = year,
                    availableYears = yearsList,
                    accountInfo = results[0] as AccountInfo?,
                    topSongs = topSongsResult,
                    topArtists = topArtistsResult,
                    top5Albums = topAlbumsResult,
                    topAlbum = topAlbumsResult.firstOrNull(),
                    uniqueSongCount = uniqueSongCount,
                    uniqueArtistCount = uniqueArtistCount,
                    totalAlbums = results[6] as Int,
                    totalMinutes = totalMinutes,
                    isLocked = year < WrappedConstants.year(),
                    soundStatus = computeSoundStatus(totalMinutes, uniqueSongCount, uniqueArtistCount, eligible),
                    firstSongTitle = firstSong?.title.orEmpty(),
                    playlistCreationState = when {
                        playlistExists -> PlaylistCreationState.Success
                        yearChanged -> PlaylistCreationState.Idle
                        else -> it.playlistCreationState
                    },
                )
            }
        }

        generatePlaylistMap(year)
        _state.update { it.copy(year = year, availableYears = yearsList, isDataReady = true) }
        Timber.tag("WrappedManager").d("Wrapped data preparation finished for $year")
    }

    private suspend fun withPictures(
        artists: List<Artist>,
        from: LocalDateTime,
        to: LocalDateTime,
    ): List<Artist> =
        withContext(Dispatchers.IO) {
            artists
                .map { artist ->
                    async {
                        if (!artist.artist.thumbnailUrl.isNullOrBlank()) return@async artist
                        val online =
                            if (artist.id.startsWith("UC")) {
                                YouTube.artist(artist.id).getOrNull()?.artist?.thumbnail
                            } else {
                                null
                            }
                        if (!online.isNullOrBlank()) {
                            runCatching { databaseDao.update(artist.artist.copy(thumbnailUrl = online)) }
                            return@async artist.copy(artist = artist.artist.copy(thumbnailUrl = online))
                        }
                        val songCover =
                            runCatching {
                                databaseDao
                                    .artistSongs(artist.id, ArtistSongSortType.PLAY_TIME, true, from, to)
                                    .first()
                                    .firstOrNull()
                                    ?.song
                                    ?.thumbnailUrl
                            }.getOrNull()
                        if (songCover.isNullOrBlank()) artist else artist.copy(artist = artist.artist.copy(thumbnailUrl = songCover))
                    }
                }.awaitAll()
        }

    fun dispose() {
        scope.cancel()
    }
}
