package com.yttube.ui

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.Intent
import android.util.Rational
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.OndemandVideo
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Subscriptions
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.yttube.data.ChannelRef
import com.yttube.data.Downloader
import com.yttube.data.InnertubeClient
import com.yttube.data.LibraryStore
import com.yttube.data.VideoItem
import com.yttube.data.VideoStreams
import com.yttube.player.PlaybackEngine
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

@Composable
fun VideoScreen(
    item: VideoItem,
    audioOnlyInitial: Boolean,
    innertube: InnertubeClient,
    library: LibraryStore,
    onClose: () -> Unit,
    onOpenNext: (VideoItem) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var streams by remember(item.id) { mutableStateOf<VideoStreams?>(null) }
    var error by remember(item.id) { mutableStateOf<String?>(null) }
    var loading by remember(item.id) { mutableStateOf(true) }
    val upNextState = remember(item.id) { mutableStateOf<List<VideoItem>>(emptyList()) }
    var upNext by upNextState
    var audioOnly by remember(item.id) { mutableStateOf(audioOnlyInitial) }
    var selectedItag by remember(item.id) { mutableStateOf<Int?>(null) }
    var disliked by remember(item.id) { mutableStateOf(false) }
    var expandedDesc by remember(item.id) { mutableStateOf(false) }

    var posMs by remember { mutableLongStateOf(0L) }
    var durMs by remember { mutableLongStateOf(0L) }
    var playing by remember { mutableStateOf(false) }
    var speed by remember { mutableFloatStateOf(1f) }

    var showQuality by remember { mutableStateOf(false) }
    var showSpeed by remember { mutableStateOf(false) }
    var showSleep by remember { mutableStateOf(false) }
    var showDownload by remember { mutableStateOf(false) }
    var downloadProgress by remember { mutableStateOf<Float?>(null) }
    var downloadMsg by remember { mutableStateOf<String?>(null) }
    var sleepMinutes by remember { mutableIntStateOf(0) }
    var sleepJob by remember { mutableStateOf<Job?>(null) }

    fun replayCurrent() {
        val s = streams ?: return
        val p = PlaybackEngine.player(context)
        val keep = p.currentPosition
        runCatching {
            PlaybackEngine.playStreams(context, s, audioOnly, selectedItag)
            if (keep > 0) p.seekTo(keep)
        }
    }

    LaunchedEffect(item.id) {
        loading = true; error = null
        try {
            val s = innertube.player(item.id)
            streams = s
            library.recordHistory(
                VideoItem(
                    id = s.videoId,
                    title = s.title.ifBlank { item.title },
                    author = s.author.ifBlank { item.author },
                    thumbUrl = item.thumbUrl,
                    durationText = item.durationText,
                    viewsText = item.viewsText
                )
            )
            PlaybackEngine.playStreams(context, s, audioOnlyInitial)
            upNext = innertube.next(item.id)
        } catch (e: Exception) {
            error = e.message ?: "Gagal memuat video"
        }
        loading = false
    }

    // Autoplay berikutnya saat video selesai.
    val enginePlayer = remember { PlaybackEngine.player(context) }
    DisposableEffect(enginePlayer) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED) {
                    upNextState.value.firstOrNull()?.let { onOpenNext(it) }
                }
            }
        }
        enginePlayer.addListener(listener)
        onDispose {
            enginePlayer.removeListener(listener)
            sleepJob?.cancel()
        }
    }

    // Poll posisi untuk seekbar & tombol play/pause.
    LaunchedEffect(item.id) {
        while (true) {
            delay(400)
            if (PlaybackEngine.currentVideoId == item.id) {
                val p = PlaybackEngine.player(context)
                posMs = p.currentPosition
                durMs = if (p.duration > 0) p.duration else 0L
                playing = p.isPlaying
            }
        }
    }

    fun setSleep(minutes: Int) {
        sleepMinutes = minutes
        sleepJob?.cancel()
        if (minutes > 0) {
            sleepJob = scope.launch {
                delay(minutes * 60_000L)
                PlaybackEngine.player(context).pause()
                sleepMinutes = 0
            }
        }
    }

    fun startDownload(kind: String) {
        val s = streams ?: return
        downloadMsg = null
        scope.launch {
            downloadProgress = 0f
            try {
                val saved = if (kind == "audio") {
                    Downloader.downloadAudio(context, s) { downloadProgress = it }
                } else {
                    Downloader.downloadVideo(context, s) { downloadProgress = it }
                }
                library.addDownload(saved)
                downloadMsg = "Tersimpan: ${saved.fileName}"
            } catch (e: Exception) {
                downloadMsg = "Unduhan gagal: ${e.message}"
            } finally {
                downloadProgress = null
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        // Bar atas: kembali, PiP, bagikan.
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onClose) {
                Icon(Icons.Filled.ArrowBack, contentDescription = "Kembali")
            }
            Spacer(Modifier.weight(1f))
            if (!audioOnly) {
                IconButton(onClick = {
                    runCatching {
                        (context as? Activity)?.enterPictureInPictureMode(
                            PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9)).build()
                        )
                    }
                }) {
                    Icon(Icons.Filled.PictureInPictureAlt, contentDescription = "Picture in picture")
                }
            }
            IconButton(onClick = {
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, "https://www.youtube.com/watch?v=${item.id}")
                }
                context.startActivity(Intent.createChooser(intent, "Bagikan"))
            }) {
                Icon(Icons.Filled.Share, contentDescription = "Bagikan")
            }
        }

        // Permukaan video / artwork mode musik.
        Box(
            Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black)
        ) {
            when {
                loading && streams == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Color.White)
                }
                error != null -> Box(Modifier.fillMaxSize().padding(20.dp), contentAlignment = Alignment.Center) {
                    Text(error ?: "", color = Color.White)
                }
                audioOnly -> {
                    NetworkImage(item.thumbUrl, modifier = Modifier.fillMaxSize())
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Filled.MusicNote,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(72.dp)
                        )
                    }
                }
                else -> AndroidView(
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            player = PlaybackEngine.player(ctx)
                            useController = false
                            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        // Kontrol putar.
        Column(Modifier.padding(horizontal = 12.dp)) {
            Slider(
                value = if (durMs > 0) posMs.toFloat() / durMs.toFloat() else 0f,
                onValueChange = { posMs = (it * durMs).toLong() },
                onValueChangeFinished = {
                    PlaybackEngine.player(context).seekTo(posMs)
                },
                modifier = Modifier.fillMaxWidth()
            )
            Row(Modifier.fillMaxWidth()) {
                Text(formatTime(posMs), style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.weight(1f))
                Text(
                    if (streams?.isLive == true) "LIVE" else formatTime(durMs),
                    style = MaterialTheme.typography.bodySmall
                )
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = {
                    val p = PlaybackEngine.player(context)
                    if (p.isPlaying) p.pause() else p.play()
                    playing = !playing
                }) {
                    Icon(
                        if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (playing) "Jeda" else "Putar",
                        modifier = Modifier.size(44.dp)
                    )
                }
                Spacer(Modifier.width(16.dp))
                IconButton(
                    onClick = { upNext.firstOrNull()?.let { onOpenNext(it) } },
                    enabled = upNext.isNotEmpty()
                ) {
                    Icon(Icons.Filled.SkipNext, contentDescription = "Berikutnya", modifier = Modifier.size(32.dp))
                }
            }
        }

        // Aksi: like, subscribe, unduh, kualitas, kecepatan, tidur, mode musik.
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            val s = streams
            val liked = s != null && library.isLiked(s.videoId)
            TextButton(onClick = {
                if (s != null) {
                    library.toggleLike(
                        VideoItem(s.videoId, s.title, s.author, item.thumbUrl, item.durationText, item.viewsText)
                    )
                    disliked = false
                }
            }) {
                Icon(
                    Icons.Filled.ThumbUp, contentDescription = null,
                    tint = if (liked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.width(4.dp)); Text("Suka")
            }
            TextButton(onClick = { disliked = !disliked }) {
                Icon(
                    Icons.Filled.ThumbDown, contentDescription = null,
                    tint = if (disliked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.width(4.dp)); Text("Tidak suka")
            }
            TextButton(
                onClick = {
                    if (s != null && s.channelId.isNotBlank()) {
                        library.toggleSubscription(ChannelRef(s.channelId, s.author))
                    }
                },
                enabled = s != null && s.channelId.isNotBlank()
            ) {
                Icon(Icons.Filled.Subscriptions, contentDescription = null)
                Spacer(Modifier.width(4.dp))
                Text(
                    if (s != null && library.isSubscribed(s.channelId)) "Terdaftar" else "Berlangganan"
                )
            }
            TextButton(onClick = { showDownload = true }, enabled = s != null) {
                Icon(Icons.Filled.Download, contentDescription = null)
                Spacer(Modifier.width(4.dp)); Text("Unduh")
            }
            TextButton(onClick = { showQuality = true }, enabled = s != null && !audioOnly) {
                Icon(Icons.Filled.Settings, contentDescription = null)
                Spacer(Modifier.width(4.dp)); Text("Kualitas")
            }
            TextButton(onClick = { showSpeed = true }) {
                Text("${speed}x")
            }
            TextButton(onClick = { showSleep = true }) {
                Icon(Icons.Filled.Timer, contentDescription = null)
                Spacer(Modifier.width(4.dp))
                Text(if (sleepMinutes > 0) "${sleepMinutes}m" else "Tidur")
            }
            TextButton(onClick = {
                audioOnly = !audioOnly
                replayCurrent()
            }) {
                Icon(
                    if (audioOnly) Icons.Filled.OndemandVideo else Icons.Filled.MusicNote,
                    contentDescription = null
                )
                Spacer(Modifier.width(4.dp))
                Text(if (audioOnly) "Mode video" else "Musik saja")
            }
        }

        // Judul, deskripsi, dan antrean berikutnya.
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
            item {
                Text(
                    streams?.title?.ifBlank { item.title } ?: item.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 10.dp)
                )
                Text(
                    streams?.author.orEmpty(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp)
                )
                val desc = streams?.description.orEmpty()
                if (desc.isNotBlank()) {
                    Text(
                        desc,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = if (expandedDesc) Int.MAX_VALUE else 5,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 10.dp).clickable { expandedDesc = !expandedDesc }
                    )
                    TextButton(onClick = { expandedDesc = !expandedDesc }) {
                        Text(if (expandedDesc) "Tutup" else "Selengkapnya")
                    }
                }
                Text(
                    "Berikutnya",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)
                )
            }
            items(upNext, key = { it.id }) { next ->
                VideoRow(next, onClick = { onOpenNext(next) })
            }
        }
    }

    if (showQuality) {
        AlertDialog(
            onDismissRequest = { showQuality = false },
            title = { Text("Kualitas video") },
            text = {
                Column {
                    val best = streams?.bestVideo()?.itag
                    streams?.videoFormats()?.take(12)?.forEach { f ->
                        Row(
                            Modifier.fillMaxWidth()
                                .clickable {
                                    selectedItag = f.itag
                                    showQuality = false
                                    replayCurrent()
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "${f.qualityLabel} • ${f.bitrate / 1000} kbps",
                                modifier = Modifier.weight(1f)
                            )
                            if ((selectedItag ?: best) == f.itag) {
                                Icon(Icons.Filled.Check, contentDescription = "Dipilih")
                            }
                        }
                    }
                    if (streams == null) Text("Memuat format…")
                    if (audioOnly) Text("Mode musik aktif: hanya audio yang diputar.")
                }
            },
            confirmButton = {
                TextButton(onClick = { showQuality = false }) { Text("Tutup") }
            }
        )
    }

    if (showSpeed) {
        AlertDialog(
            onDismissRequest = { showSpeed = false },
            title = { Text("Kecepatan putar") },
            text = {
                Column {
                    listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f).forEach { sp ->
                        Row(
                            Modifier.fillMaxWidth()
                                .clickable {
                                    speed = sp
                                    PlaybackEngine.player(context).playbackParameters =
                                        PlaybackParameters(sp)
                                    showSpeed = false
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("${sp}x", modifier = Modifier.weight(1f))
                            if (speed == sp) Icon(Icons.Filled.Check, contentDescription = "Dipilih")
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showSpeed = false }) { Text("Tutup") } }
        )
    }

    if (showSleep) {
        AlertDialog(
            onDismissRequest = { showSleep = false },
            title = { Text("Timer tidur") },
            text = {
                Column {
                    listOf(0 to "Mati", 15 to "15 menit", 30 to "30 menit", 60 to "60 menit").forEach { (mins, label) ->
                        Row(
                            Modifier.fillMaxWidth()
                                .clickable { setSleep(mins); showSleep = false }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(label, modifier = Modifier.weight(1f))
                            if (sleepMinutes == mins) Icon(Icons.Filled.Check, contentDescription = "Dipilih")
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showSleep = false }) { Text("Tutup") } }
        )
    }

    if (showDownload) {
        AlertDialog(
            onDismissRequest = { if (downloadProgress == null) showDownload = false },
            title = { Text("Unduh") },
            text = {
                Column {
                    Text("Audio tersimpan ke Music/YTube, video ke Movies/YTube.")
                    Spacer(Modifier.padding(top = 8.dp))
                    Button(
                        onClick = { startDownload("audio") },
                        enabled = downloadProgress == null && streams != null,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Audio saja (hemat kuota)") }
                    Spacer(Modifier.padding(top = 8.dp))
                    Button(
                        onClick = { startDownload("video") },
                        enabled = downloadProgress == null && streams != null,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Video + audio (MP4)") }
                    downloadProgress?.let { p ->
                        Spacer(Modifier.padding(top = 12.dp))
                        LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth())
                        Text("${(p * 100).toInt()}%")
                    }
                    downloadMsg?.let {
                        Spacer(Modifier.padding(top = 8.dp))
                        Text(it, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { if (downloadProgress == null) showDownload = false },
                    enabled = downloadProgress == null
                ) { Text("Tutup") }
            }
        )
    }
}

private fun formatTime(ms: Long): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    else String.format(Locale.US, "%d:%02d", m, s)
}
