package com.yttube.ui

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.yttube.data.ChannelRef
import com.yttube.data.InnertubeClient
import com.yttube.data.AccountStore
import com.yttube.data.LibraryStore
import com.yttube.data.PlaylistRef
import com.yttube.data.YoutubeDataClient
import com.yttube.data.VideoItem
import com.yttube.player.PlaybackEngine
import kotlinx.coroutines.delay

/** Palet YT Tube sendiri: latar gelap netral + aksen coral. */
private val Bg = Color(0xFF0F0F12)
private val SurfaceCard = Color(0xFF1B1B20)
private val Accent = Color(0xFFFF4E45)
private val OnBg = Color(0xFFF2F2F5)
private val Muted = Color(0xFF9A9AA5)

@Composable
fun YTubeTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Accent,
            onPrimary = Color.White,
            background = Bg,
            onBackground = OnBg,
            surface = SurfaceCard,
            onSurface = OnBg,
            surfaceVariant = Color(0xFF26262E),
            onSurfaceVariant = Muted,
            secondary = Accent
        ),
        content = content
    )
}

sealed interface Screen {
    data object Main : Screen
    data class Search(val query: String) : Screen
    data class Player(val item: VideoItem, val audioOnly: Boolean) : Screen
    data class Channel(val channel: ChannelRef) : Screen
    data class Playlist(val playlist: PlaylistRef) : Screen
}

@Composable
fun YTubeApp(
    initialVideoId: String? = null,
    onDeepLinkHandled: () -> Unit = {}
) {
    val context = LocalContext.current
    val innertube = remember { InnertubeClient() }
    val library = remember { LibraryStore(context.applicationContext) }
    val accountStore = remember { AccountStore(context.applicationContext) }
    val ytData = remember(accountStore) { YoutubeDataClient(accountStore) }
    val syncState = remember { AccountSyncState() }
    val appScope = rememberCoroutineScope()

    // Login dari sesi sebelumnya: sinkronkan akun begitu aplikasi dibuka.
    LaunchedEffect(Unit) {
        if (accountStore.isLoggedIn) {
            syncState.refresh(appScope, ytData, innertube, accountStore)
        }
    }

    var tab by remember { mutableIntStateOf(0) }
    var screen by remember { mutableStateOf<Screen>(Screen.Main) }
    var nowPlaying by remember { mutableStateOf<VideoItem?>(null) }
    var nowPlayingLocal by remember { mutableStateOf(false) }

    fun openVideo(item: VideoItem, audioOnly: Boolean) {
        nowPlaying = item
        nowPlayingLocal = false
        screen = Screen.Player(item, audioOnly)
    }

    LaunchedEffect(initialVideoId) {
        if (!initialVideoId.isNullOrBlank()) {
            openVideo(VideoItem(initialVideoId, ""), false)
            onDeepLinkHandled()
        }
    }

    BackHandler {
        when (screen) {
            is Screen.Player, is Screen.Search, is Screen.Channel, is Screen.Playlist -> screen = Screen.Main
            else -> if (tab != 0) tab = 0 else (context as? Activity)?.finish()
        }
    }

    Scaffold(
        containerColor = Bg,
        bottomBar = {
            if (screen == Screen.Main) {
                NavigationBar(containerColor = SurfaceCard) {
                    val items = listOf(
                        Icons.Filled.Home to "Beranda",
                        Icons.Filled.MusicNote to "Musik",
                        Icons.Filled.Folder to "Koleksi",
                        Icons.Filled.Person to "Saya"
                    )
                    items.forEachIndexed { index, (icon, label) ->
                        NavigationBarItem(
                            selected = tab == index,
                            onClick = { tab = index },
                            icon = { Icon(icon, contentDescription = label) },
                            label = { Text(label) }
                        )
                    }
                }
            }
        }
    ) { padding ->
        Box(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .background(Bg)
        ) {
            when (val s = screen) {
                is Screen.Player -> VideoScreen(
                    item = s.item,
                    audioOnlyInitial = s.audioOnly,
                    innertube = innertube,
                    library = library,
                    account = accountStore,
                    ytData = ytData,
                    syncState = syncState,
                    onClose = { screen = Screen.Main },
                    onOpenNext = { item -> openVideo(item, PlaybackEngine.audioOnly) }
                )

                is Screen.Search -> SearchScreen(
                    initialQuery = s.query,
                    innertube = innertube,
                    onBack = { screen = Screen.Main },
                    onOpen = { item -> openVideo(item, false) }
                )

                is Screen.Channel -> ChannelScreen(
                    channel = s.channel,
                    innertube = innertube,
                    onBack = { screen = Screen.Main },
                    onOpen = { item -> openVideo(item, false) }
                )

                is Screen.Playlist -> PlaylistScreen(
                    playlist = s.playlist,
                    ytData = ytData,
                    onBack = { screen = Screen.Main },
                    onOpen = { item -> openVideo(item, false) }
                )

                else -> Column(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        when (tab) {
                            0 -> HomeScreen(
                                innertube = innertube,
                                onSearch = { screen = Screen.Search(it) },
                                onOpen = { item -> openVideo(item, false) }
                            )
                            1 -> MusicScreen(
                                innertube = innertube,
                                onOpen = { item -> openVideo(item, true) }
                            )
                            2 -> LibraryScreen(
                                library = library,
                                innertube = innertube,
                                account = accountStore,
                                syncState = syncState,
                                onOpenPlaylist = { screen = Screen.Playlist(it) },
                                onOpenChannel = { screen = Screen.Channel(it) },
                                onOpenVideo = { item -> openVideo(item, false) },
                                onPlayLocal = { item, uriString, audio ->
                                    PlaybackEngine.playUri(
                                        context, uriString.toUri(), item.id, audio
                                    )
                                    nowPlaying = item
                                    nowPlayingLocal = true
                                }
                            )
                            else -> SettingsScreen(
                                library = library,
                                account = accountStore,
                                ytData = ytData,
                                syncState = syncState,
                                innertube = innertube
                            )
                        }
                    }
                    nowPlaying?.let { item ->
                        MiniPlayer(
                            item = item,
                            onOpen = {
                                if (!nowPlayingLocal) {
                                    screen = Screen.Player(item, PlaybackEngine.audioOnly)
                                } else {
                                    tab = 2
                                }
                            },
                            onClose = {
                                val p = PlaybackEngine.player(context)
                                p.stop()
                                p.clearMediaItems()
                                nowPlaying = null
                                nowPlayingLocal = false
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MiniPlayer(
    item: VideoItem,
    onOpen: () -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    var playing by remember(item.id) { mutableStateOf(false) }
    LaunchedEffect(item.id) {
        while (true) {
            if (PlaybackEngine.currentVideoId == item.id) {
                playing = PlaybackEngine.player(context).isPlaying
            }
            delay(600)
        }
    }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable { onOpen() }
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        NetworkImage(
            url = item.thumbUrl,
            modifier = Modifier.size(width = 92.dp, height = 52.dp)
                .clip(RoundedCornerShape(8.dp))
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                item.title.ifBlank { "Sedang diputar" },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                item.author,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        IconButton(onClick = {
            val p = PlaybackEngine.player(context)
            if (p.isPlaying) p.pause() else p.play()
            playing = !playing
        }) {
            Icon(
                if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                contentDescription = if (playing) "Jeda" else "Putar"
            )
        }
        IconButton(onClick = onClose) {
            Icon(Icons.Filled.Close, contentDescription = "Berhenti")
        }
    }
    Spacer(Modifier.height(2.dp))
}
