package com.yttube.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.yttube.data.AccountStore
import com.yttube.data.InnertubeClient
import com.yttube.data.PlaylistRef
import com.yttube.data.RemoteSubscription
import com.yttube.data.VideoItem
import com.yttube.data.YoutubeDataClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * State sinkronisasi akun: subscriptions, playlists, liked, watch later,
 * dan riwayat yang ditarik dari akun Google pengguna setelah login.
 * Koleksi lokal (LibraryStore) tetap menjadi sumber saat belum login;
 * UI menggabungkan keduanya (versi remote didahulukan).
 */
class AccountSyncState {
    var subs by mutableStateOf<List<RemoteSubscription>>(emptyList())
    var playlists by mutableStateOf<List<PlaylistRef>>(emptyList())
    var liked by mutableStateOf<List<VideoItem>>(emptyList())
    var watchLater by mutableStateOf<List<VideoItem>>(emptyList())
    var history by mutableStateOf<List<VideoItem>>(emptyList())
    var status by mutableStateOf<String?>(null)
    var syncing by mutableStateOf(false)

    fun refresh(
        scope: CoroutineScope,
        ytData: YoutubeDataClient,
        innertube: InnertubeClient,
        account: AccountStore
    ) {
        if (!account.isLoggedIn || syncing) return
        syncing = true
        status = "Menyinkronkan…"
        scope.launch {
            var ok = 0
            runCatching { subs = ytData.subscriptions(); ok++ }
            runCatching { playlists = ytData.playlists(); ok++ }
            runCatching { liked = ytData.playlistItems("LL"); ok++ }
            runCatching { watchLater = ytData.playlistItems("WL"); ok++ }
            runCatching {
                account.accessToken?.let { token ->
                    history = innertube.browseFeed("FEhistory", token)
                }
                ok++
            }
            status = if (ok > 0) {
                "Disinkronkan: ${subs.size} langganan • ${liked.size} disukai • " +
                    "${playlists.size} playlist • ${history.size} riwayat"
            } else {
                "Sinkronisasi gagal — periksa koneksi lalu coba lagi."
            }
            syncing = false
        }
    }

    fun clear() {
        subs = emptyList()
        playlists = emptyList()
        liked = emptyList()
        watchLater = emptyList()
        history = emptyList()
        status = null
        syncing = false
    }
}
