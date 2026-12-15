package com.yttube.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.OndemandVideo
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yttube.BuildConfig
import com.yttube.data.ChannelRef
import com.yttube.data.InnertubeClient
import com.yttube.data.AccountStore
import com.yttube.data.DeviceCode
import com.yttube.data.LibraryStore
import com.yttube.data.OAuthException
import com.yttube.data.PlaylistRef
import com.yttube.data.YoutubeDataClient
import kotlinx.coroutines.delay
import com.yttube.data.UpdateChecker
import com.yttube.data.UpdateInfo
import com.yttube.data.VideoItem
import kotlinx.coroutines.launch

@Composable
private fun SectionTitle(text: String, trailing: @Composable (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        trailing?.invoke()
    }
}

@Composable
fun LibraryScreen(
    library: LibraryStore,
    innertube: InnertubeClient,
    account: AccountStore,
    syncState: AccountSyncState,
    onOpenPlaylist: (PlaylistRef) -> Unit,
    onOpenChannel: (ChannelRef) -> Unit,
    onOpenVideo: (VideoItem) -> Unit,
    onPlayLocal: (VideoItem, String, Boolean) -> Unit
) {
    val lib = library.library
    val allSubs = (syncState.subs.map { it.channel } + lib.subscriptions).distinctBy { it.id }
    val likedAll = (syncState.liked + lib.liked).distinctBy { it.id }
    val historyAll = (syncState.history + lib.history).distinctBy { it.id }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(14.dp)) {
        item {
            Text("Koleksi", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        }

        item {
            SectionTitle("Langganan")
            if (allSubs.isEmpty()) {
                Text(
                    "Belum ada channel. Berlangganan dari layar video.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium
                )
            } else {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    contentPadding = PaddingValues(vertical = 4.dp)
                ) {
                    items(allSubs, key = { it.id }) { ch ->
                        Column(
                            Modifier.width(72.dp).clickable { onOpenChannel(ch) },
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(
                                Modifier.size(56.dp).clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.surfaceVariant),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    ch.name.take(1).uppercase().ifBlank { "?" },
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            Text(
                                ch.name,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodySmall,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                        }
                    }
                }
            }
        }

        if (account.isLoggedIn) {
            item {
                SectionTitle("Playlist saya")
                if (syncState.playlists.isEmpty()) {
                    Text(
                        "Belum ada playlist akun yang disinkronkan.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            items(syncState.playlists, key = { it.id }) { pl ->
                Row(
                    Modifier.fillMaxWidth().clickable { onOpenPlaylist(pl) }.padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier.size(48.dp).clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Filled.List,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(pl.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                        Text("${pl.itemCount} video", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        item {
            SectionTitle("Disukai")
            if (likedAll.isEmpty()) {
                Text("Video yang ditandai suka akan muncul di sini.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        items(likedAll, key = { "liked_${it.id}" }) { item ->
            VideoRow(item, onClick = { onOpenVideo(item) })
        }

        if (syncState.watchLater.isNotEmpty()) {
            item { SectionTitle("Tonton nanti (akun)") }
            items(syncState.watchLater, key = { "wl_${it.id}" }) { item ->
                VideoRow(item, onClick = { onOpenVideo(item) })
            }
        }

        item {
            SectionTitle("Riwayat tontonan") {
                if (lib.history.isNotEmpty()) {
                    IconButton(onClick = { library.clearHistory() }) {
                        Icon(Icons.Filled.Delete, contentDescription = "Hapus riwayat")
                    }
                }
            }
            if (lib.history.isEmpty()) {
                Text("Belum ada riwayat.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        items(historyAll, key = { "hist_${it.id}" }) { item ->
            VideoRow(item, onClick = { onOpenVideo(item) })
        }

        item {
            SectionTitle("Unduhan")
            if (lib.downloads.isEmpty()) {
                Text("Audio/video yang diunduh tersimpan di Music/YTube dan Movies/YTube.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        items(lib.downloads, key = { it.uriString }) { dl ->
            Row(
                Modifier.fillMaxWidth()
                    .clickable {
                        onPlayLocal(
                            VideoItem(dl.videoId, dl.title, dl.author),
                            dl.uriString,
                            dl.kind == "audio"
                        )
                    }
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier.size(width = 56.dp, height = 56.dp).clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        if (dl.kind == "audio") Icons.Filled.MusicNote else Icons.Filled.OndemandVideo,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(dl.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "${dl.author} • ${if (dl.kind == "audio") "Audio" else "Video"}",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
fun ChannelScreen(
    channel: ChannelRef,
    innertube: InnertubeClient,
    onBack: () -> Unit,
    onOpen: (VideoItem) -> Unit
) {
    var items by remember(channel.id) { mutableStateOf<List<VideoItem>>(emptyList()) }
    var loading by remember(channel.id) { mutableStateOf(true) }
    var error by remember(channel.id) { mutableStateOf<String?>(null) }

    LaunchedEffect(channel.id) {
        try {
            items = innertube.channel(channel.id)
        } catch (e: Exception) {
            error = e.message ?: "Gagal memuat channel"
        }
        loading = false
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.Filled.ArrowBack, contentDescription = "Kembali")
            }
            Column {
                Text(channel.name.ifBlank { channel.id }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(channel.id, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        when {
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            error != null -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Text(error ?: "")
            }
            else -> LazyColumn(Modifier.fillMaxSize()) {
                items(items, key = { it.id }) { item -> VideoRow(item, onClick = { onOpen(item) }) }
            }
        }
    }
}

@Composable
fun SettingsScreen(
    library: LibraryStore,
    account: AccountStore,
    ytData: YoutubeDataClient,
    syncState: AccountSyncState,
    innertube: InnertubeClient
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var loginCode by remember { mutableStateOf<DeviceCode?>(null) }
    var loginBusy by remember { mutableStateOf(false) }
    var loginMsg by remember { mutableStateOf<String?>(null) }

    fun startLogin() {
        loginBusy = true
        loginMsg = null
        scope.launch {
            try {
                loginCode = ytData.requestDeviceCode()
            } catch (e: Exception) {
                loginMsg = "Gagal meminta kode: ${e.message}"
            }
            loginBusy = false
        }
    }

    LaunchedEffect(loginCode?.deviceCode) {
        val code = loginCode ?: return@LaunchedEffect
        var interval = code.interval.coerceAtLeast(3)
        val deadline = System.currentTimeMillis() + code.expiresIn * 1000L
        while (System.currentTimeMillis() < deadline && loginCode != null) {
            try {
                val tokens = ytData.pollTokenOnce(code.deviceCode)
                ytData.finishLogin(tokens)
                loginCode = null
                loginMsg = "Login berhasil sebagai ${account.channelTitle.orEmpty()}."
                syncState.refresh(scope, ytData, innertube, account)
                break
            } catch (e: OAuthException) {
                when (e.oauthError) {
                    "authorization_pending" ->
                        loginMsg = "Menunggu persetujuan di halaman Google…"
                    "slow_down" -> interval += 5
                    else -> {
                        loginMsg = "Login gagal: ${e.oauthError}"
                        loginCode = null
                        break
                    }
                }
            } catch (e: Exception) {
                loginMsg = "Login gagal: ${e.message}"
                loginCode = null
                break
            }
            delay((interval * 1000).toLong())
        }
        if (loginCode != null) {
            loginMsg = "Kode kedaluwarsa — minta kode baru."
            loginCode = null
        }
    }

    var checking by remember { mutableStateOf(false) }
    var updateInfo by remember { mutableStateOf<UpdateInfo?>(null) }
    var updateMsg by remember { mutableStateOf<String?>(null) }
    var downloading by remember { mutableStateOf(false) }
    var downloadProgress by remember { mutableStateOf(0f) }

    val lib = library.library

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)
    ) {
        Text("Saya", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)

        Spacer(Modifier.height(14.dp))
        if (!account.isLoggedIn) {
            Column(
                Modifier.fillMaxWidth()
                    .clip(androidx.compose.foundation.shape.RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(16.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(52.dp).clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Filled.Person, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Mode lokal berdikari", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(
                            "Login untuk menyinkronkan langganan, riwayat, yang disukai, dan playlist ke akun Google kamu.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = { startLogin() },
                    enabled = !loginBusy && loginCode == null,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (loginBusy) "Meminta kode…" else "Login dengan kode TV")
                }
                loginCode?.let { code ->
                    Spacer(Modifier.height(14.dp))
                    Text("Kode kamu:", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(code.userCode, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    Text(code.verificationUrl, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(onClick = {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(code.verificationUrl)))
                        }) { Text("Buka halaman aktivasi") }
                        OutlinedButton(onClick = { loginCode = null; loginMsg = "Login dibatalkan." }) { Text("Batal") }
                    }
                }
                loginMsg?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        } else {
            Column(
                Modifier.fillMaxWidth()
                    .clip(androidx.compose.foundation.shape.RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(16.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(52.dp).clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            (account.channelTitle?.take(1)?.uppercase() ?: "?"),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(account.channelTitle ?: "Akun Google", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(account.channelId.orEmpty(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                syncState.status?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = { syncState.refresh(scope, ytData, innertube, account) },
                        enabled = !syncState.syncing
                    ) { Text(if (syncState.syncing) "Menyinkronkan…" else "Sinkronkan sekarang") }
                    OutlinedButton(onClick = {
                        scope.launch {
                            ytData.revoke()
                            account.clear()
                            syncState.clear()
                            loginMsg = "Kamu sudah keluar."
                        }
                    }) { Text("Keluar") }
                }
                loginMsg?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        SectionTitle("Aplikasi")
        Button(
            onClick = {
                checking = true; updateMsg = null
                scope.launch {
                    try {
                        val info = UpdateChecker.fetchLatest()
                        updateInfo = info
                        updateMsg = if (info == null) {
                            "Sudah versi terbaru (${BuildConfig.VERSION_NAME})."
                        } else {
                            "Versi ${info.version} tersedia."
                        }
                    } catch (e: Exception) {
                        updateMsg = "Gagal memeriksa update: ${e.message}"
                    }
                    checking = false
                }
            },
            enabled = !checking,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Filled.Refresh, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(if (checking) "Memeriksa…" else "Cek pembaruan")
        }
        updateMsg?.let {
            Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 10.dp))
        }
        updateInfo?.let { info ->
            Spacer(Modifier.height(10.dp))
            Column(
                Modifier.fillMaxWidth()
                    .clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(14.dp)
            ) {
                Text("YT Tube ${info.version}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    "Ukuran APK ±${info.sizeBytes / (1024 * 1024)} MB",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall
                )
                Spacer(Modifier.height(10.dp))
                if (downloading) {
                    LinearProgressIndicator(progress = { downloadProgress }, modifier = Modifier.fillMaxWidth())
                    Text("${(downloadProgress * 100).toInt()}% terunduh", style = MaterialTheme.typography.bodySmall)
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(onClick = {
                            downloading = true
                            scope.launch {
                                try {
                                    val file = UpdateChecker.downloadApk(context, info) { downloadProgress = it }
                                    downloading = false
                                    UpdateChecker.install(context, file)
                                } catch (e: Exception) {
                                    downloading = false
                                    updateMsg = "Unduhan gagal: ${e.message}"
                                }
                            }
                        }) { Text("Unduh & pasang") }
                        OutlinedButton(onClick = {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse(info.pageUrl))
                            )
                        }) { Text("Halaman rilis") }
                    }
                }
            }
        }

        SectionTitle("Data lokal")
        Text(
            "Disukai ${lib.liked.size} • Riwayat ${lib.history.size} • Langganan ${lib.subscriptions.size} • Unduhan ${lib.downloads.size}",
            style = MaterialTheme.typography.bodyMedium
        )
        Spacer(Modifier.height(10.dp))
        OutlinedButton(
            onClick = { library.clearHistory() },
            enabled = lib.history.isNotEmpty(),
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Filled.Delete, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Hapus riwayat tontonan")
        }

        SectionTitle("Tentang")
        Column(
            Modifier.fillMaxWidth()
                .clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surface)
                .padding(14.dp)
        ) {
            Text("YT Tube ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Text("Client YouTube berdikari — Kotlin, Jetpack Compose, Media3, OkHttp.", style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(4.dp))
            Text("Kode aplikasi ini ditulis sendiri dari nol. SyTube/SmartTube (MIT) hanya menjadi referensi daftar fitur, bukan basis kode.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            Text("Lisensi MIT. Lihat NOTICE.md di repo.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(28.dp))
    }
}


@Composable
fun PlaylistScreen(
    playlist: PlaylistRef,
    ytData: YoutubeDataClient,
    onBack: () -> Unit,
    onOpen: (VideoItem) -> Unit
) {
    var items by remember(playlist.id) { mutableStateOf<List<VideoItem>>(emptyList()) }
    var loading by remember(playlist.id) { mutableStateOf(true) }
    var error by remember(playlist.id) { mutableStateOf<String?>(null) }

    LaunchedEffect(playlist.id) {
        try {
            items = ytData.playlistItems(playlist.id)
        } catch (e: Exception) {
            error = e.message ?: "Gagal memuat playlist"
        }
        loading = false
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.Filled.ArrowBack, contentDescription = "Kembali")
            }
            Column {
                Text(playlist.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${items.size} video", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        when {
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            error != null -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Text(error ?: "")
            }
            else -> LazyColumn(Modifier.fillMaxSize()) {
                items(items, key = { it.id }) { item -> VideoRow(item, onClick = { onOpen(item) }) }
            }
        }
    }
}
