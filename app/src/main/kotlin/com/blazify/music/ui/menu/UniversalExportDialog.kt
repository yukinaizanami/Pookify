package com.blazify.music.ui.menu

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.blazify.music.R
import com.blazify.music.utils.CrossShareTarget
import com.blazify.music.utils.ExportTrack
import com.blazify.music.utils.UniversalFileFormat
import com.blazify.music.utils.UniversalPlaylistExporter
import com.blazify.music.utils.getExportFileUri
import com.blazify.music.utils.saveToPublicDocuments

/**
 * Guided 2-step Export & Cross-Share dialog:
 * Step 1: Choose which app (Spotify, Apple Music, YouTube Music, Tidal, Deezer, JioSaavn, Gaana...).
 * Step 2: Automatically resolves direct track links + ISRC and provides 1-tap export & open actions.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun UniversalExportDialog(
    playlistName: String,
    tracks: List<ExportTrack>,
    initialTab: Int = 0,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current

    var selectedTab by remember { mutableIntStateOf(initialTab.coerceIn(0, 2)) }
    var target by remember { mutableStateOf<CrossShareTarget?>(null) }
    var resolvedTracks by remember(tracks) { mutableStateOf(tracks) }
    var resolving by remember { mutableStateOf(false) }
    var resolvedCount by remember { mutableIntStateOf(0) }
    var fileFormat by remember { mutableStateOf(UniversalFileFormat.CSV) }

    val activeTarget = target ?: CrossShareTarget.SPOTIFY

    LaunchedEffect(target, tracks) {
        val picked = target ?: return@LaunchedEffect
        if (picked != CrossShareTarget.YOUTUBE_MUSIC &&
            picked != CrossShareTarget.GAANA &&
            picked != CrossShareTarget.SOUNDCLOUD &&
            resolvedTracks.isNotEmpty()
        ) {
            resolving = true
            resolvedCount = 0
            resolvedTracks = UniversalPlaylistExporter.resolveTracks(
                tracks = resolvedTracks,
                target = picked,
            ) { done, _ -> resolvedCount = done }
            resolving = false
        }
    }

    val directMatches = remember(resolvedTracks, activeTarget) {
        resolvedTracks.count { UniversalPlaylistExporter.isDirectMatch(it, activeTarget) }
    }
    val universalLink = remember(playlistName, resolvedTracks) {
        UniversalPlaylistExporter.buildUniversalShareUrl(playlistName, resolvedTracks)
    }
    val qrLink = remember(playlistName, resolvedTracks) {
        UniversalPlaylistExporter.buildQrShareUrl(playlistName, resolvedTracks)
    }
    val youtubeBatches = remember(resolvedTracks) {
        UniversalPlaylistExporter.youtubeBatchPlaylistUrls(resolvedTracks)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text(
                    text = if (selectedTab == 0 && target == null) {
                        "Export Playlist — Which App?"
                    } else if (selectedTab == 0) {
                        "Export to ${activeTarget.label}"
                    } else {
                        "Universal Export & Cross-Share"
                    },
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "$playlistName • ${tracks.size} tracks",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                TabRow(selectedTabIndex = selectedTab) {
                    Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("Which App?") })
                    Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("Link & QR") })
                    Tab(selected = selectedTab == 2, onClick = { selectedTab = 2 }, text = { Text("Files") })
                }

                when (selectedTab) {
                    0 -> if (target == null) {
                        Text(
                            text = "Choose which app to export \"$playlistName\" to:",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            CrossShareTarget.entries.forEach { entry ->
                                OutlinedButton(
                                    onClick = { target = entry },
                                    shape = RoundedCornerShape(12.dp),
                                ) {
                                    Text(entry.label, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    } else {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = activeTarget.subtitle +
                                    if (directMatches > 0) " ($directMatches/${resolvedTracks.size} direct links)" else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = { target = null }) {
                                Text("Change App")
                            }
                        }

                        if (resolving) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                val progress = if (tracks.isEmpty()) 1f else resolvedCount.toFloat() / tracks.size.toFloat()
                                LinearProgressIndicator(
                                    progress = { progress.coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Text(
                                    text = "Matching tracks for ${activeTarget.label} ($resolvedCount / ${tracks.size})...",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }

                        if (activeTarget == CrossShareTarget.YOUTUBE_MUSIC && youtubeBatches.isNotEmpty()) {
                            Button(
                                onClick = {
                                    // youtube.com/watch_videos builds a multi-track live queue in YouTube/Browser.
                                    openUrlInAppOrBrowser(context, youtubeBatches.first(), null)
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    if (youtubeBatches.size == 1) {
                                        "Export & Open Playlist on YouTube (${resolvedTracks.size})"
                                    } else {
                                        "Open Part 1 on YouTube (50 tracks)"
                                    },
                                )
                            }
                        } else {
                            Button(
                                onClick = {
                                    exportAndShareFile(context, playlistName, resolvedTracks, UniversalFileFormat.CSV, activeTarget)
                                },
                                enabled = resolvedTracks.isNotEmpty(),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("Export \"$playlistName\" for ${activeTarget.label} (CSV)")
                            }
                        }

                        OutlinedButton(
                            onClick = {
                                openPlaylistInOtherMusicApp(context, playlistName, resolvedTracks, activeTarget)
                            },
                            enabled = resolvedTracks.isNotEmpty(),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Send / Open Playlist (.M3U8) in Music App")
                        }

                        UniversalPlaylistExporter.transferImporterUrl(activeTarget)?.let { importerUrl ->
                            OutlinedButton(
                                onClick = { openUrlInAppOrBrowser(context, importerUrl, null) },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("Open ${activeTarget.label} Playlist Importer")
                            }
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            OutlinedButton(
                                onClick = {
                                    val text = UniversalPlaylistExporter.buildPlainText(playlistName, resolvedTracks, activeTarget)
                                    copyText(context, playlistName, text)
                                },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("Copy Links")
                            }
                            OutlinedButton(
                                onClick = {
                                    val text = UniversalPlaylistExporter.buildPlainText(playlistName, resolvedTracks, activeTarget)
                                    shareText(context, text, "Export $playlistName to ${activeTarget.label}")
                                },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("Share Pack")
                            }
                        }

                        if (resolvedTracks.isNotEmpty()) {
                            Text(
                                text = "Tap any song to open directly in ${activeTarget.label}:",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 175.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                items(resolvedTracks) { track ->
                                    val direct = UniversalPlaylistExporter.isDirectMatch(track, activeTarget)
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable {
                                                openUrlInAppOrBrowser(
                                                    context,
                                                    UniversalPlaylistExporter.trackUrl(track, activeTarget),
                                                    UniversalPlaylistExporter.nativeAndroidPackage(activeTarget),
                                                )
                                            }
                                            .padding(horizontal = 6.dp, vertical = 6.dp),
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = track.title,
                                                style = MaterialTheme.typography.bodySmall,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                text = listOf(track.artist, if (direct) "Direct Match" else "Search Link")
                                                    .filter { it.isNotBlank() }
                                                    .joinToString(" • "),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (direct) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        Text(
                                            text = "Open",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    1 -> {
                        val code = remember(qrLink) { qrCode(qrLink) }
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            if (code != null) {
                                Image(
                                    bitmap = code.asImageBitmap(),
                                    contentDescription = null,
                                    modifier = Modifier
                                        .size(210.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(Color.White)
                                        .padding(10.dp),
                                )
                            }
                            Text(
                                text = "Anyone scanning or opening this link can launch this playlist in Pookify, YouTube, Spotify, Apple Music, Tidal, Deezer, JioSaavn, or Gaana — no login or server needed.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                OutlinedButton(
                                    onClick = { copyText(context, playlistName, universalLink) },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text(stringResource(R.string.copy_link))
                                }
                                Button(
                                    onClick = { shareText(context, universalLink, playlistName) },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text(stringResource(R.string.share))
                                }
                            }
                            OutlinedButton(
                                onClick = { openUrlInAppOrBrowser(context, universalLink, null) },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("Open Cross-Share Web Hub")
                            }
                        }
                    }

                    2 -> {
                        Text(
                            text = "Export format (enriched with ${activeTarget.label} links & ISRC):",
                            style = MaterialTheme.typography.labelLarge,
                        )
                        UniversalFileFormat.entries.forEach { fmt ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { fileFormat = fmt }
                                    .padding(horizontal = 6.dp, vertical = 6.dp),
                            ) {
                                RadioButton(selected = fileFormat == fmt, onClick = null)
                                Column(modifier = Modifier.padding(start = 10.dp)) {
                                    Text(text = fmt.label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                    Text(text = fmt.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            OutlinedButton(
                                onClick = {
                                    UniversalPlaylistExporter.exportToFile(context, playlistName, resolvedTracks, fileFormat, activeTarget)
                                        .onSuccess { file ->
                                            saveToPublicDocuments(context, file, fileFormat.mimeType)
                                                .onSuccess { Toast.makeText(context, R.string.export_success, Toast.LENGTH_SHORT).show() }
                                                .onFailure { Toast.makeText(context, R.string.export_failed, Toast.LENGTH_SHORT).show() }
                                        }
                                        .onFailure { Toast.makeText(context, R.string.export_failed, Toast.LENGTH_SHORT).show() }
                                    onDismiss()
                                },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(stringResource(R.string.export_option_save))
                            }
                            Button(
                                onClick = {
                                    exportAndShareFile(context, playlistName, resolvedTracks, fileFormat, activeTarget)
                                    onDismiss()
                                },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(stringResource(R.string.export_option_share))
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.close))
            }
        },
    )
}

private fun openPlaylistInOtherMusicApp(
    context: Context,
    playlistName: String,
    tracks: List<ExportTrack>,
    target: CrossShareTarget,
) {
    UniversalPlaylistExporter.exportToFile(context, playlistName, tracks, UniversalFileFormat.M3U8, target)
        .onSuccess { file ->
            val uri: Uri = getExportFileUri(context, file)
            val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, UniversalFileFormat.M3U8.mimeType)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(viewIntent, "Open playlist in music app")
            val launched = runCatching { context.startActivity(chooser) }.isSuccess
            if (!launched) {
                exportAndShareFile(context, playlistName, tracks, UniversalFileFormat.M3U8, target)
            }
        }
        .onFailure {
            Toast.makeText(context, R.string.export_failed, Toast.LENGTH_SHORT).show()
        }
}

private fun openUrlInAppOrBrowser(
    context: Context,
    url: String,
    preferredPackage: String?,
) {
    if (!preferredPackage.isNullOrBlank()) {
        val launched = runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, url.toUri()).apply {
                    setPackage(preferredPackage)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                },
            )
        }.isSuccess
        if (launched) return
    }
    runCatching {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, url.toUri()).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
        )
    }.onFailure {
        Toast.makeText(context, R.string.export_failed, Toast.LENGTH_SHORT).show()
    }
}

private fun exportAndShareFile(
    context: Context,
    playlistName: String,
    tracks: List<ExportTrack>,
    format: UniversalFileFormat,
    target: CrossShareTarget,
) {
    UniversalPlaylistExporter.exportToFile(context, playlistName, tracks, format, target)
        .onSuccess { file ->
            val uri: Uri = getExportFileUri(context, file)
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = format.mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            runCatching {
                context.startActivity(Intent.createChooser(shareIntent, context.getString(R.string.export_playlist)))
            }.onFailure {
                Toast.makeText(context, R.string.export_failed, Toast.LENGTH_SHORT).show()
            }
        }
        .onFailure {
            Toast.makeText(context, R.string.export_failed, Toast.LENGTH_SHORT).show()
        }
}

private fun copyText(context: Context, label: String, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(context, R.string.link_copied, Toast.LENGTH_SHORT).show()
}

private fun shareText(context: Context, text: String, title: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, title)
        putExtra(Intent.EXTRA_TEXT, text)
    }
    runCatching {
        context.startActivity(Intent.createChooser(intent, title))
    }
}
