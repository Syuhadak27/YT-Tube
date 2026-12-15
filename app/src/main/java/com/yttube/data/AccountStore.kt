package com.yttube.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Penyimpanan sesi akun (token OAuth + identitas channel) di preferensi
 * privat aplikasi. Token hanya hidup di HP pengguna; tidak pernah
 * dikirim ke developer. Bisa dicabut kapan saja lewat tombol Keluar
 * (memanggil endpoint revoke Google) atau dari halaman keamanan akun Google.
 */
class AccountStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences("yttube_account", Context.MODE_PRIVATE)

    var accessToken: String? by mutableStateOf(prefs.getString("access", null))
        private set
    var refreshToken: String? by mutableStateOf(prefs.getString("refresh", null))
        private set
    var channelId: String? by mutableStateOf(prefs.getString("channel_id", null))
        private set
    var channelTitle: String? by mutableStateOf(prefs.getString("channel_title", null))
        private set

    private var expiresAtSec: Long = prefs.getLong("expires_at", 0L)

    val isLoggedIn: Boolean get() = !accessToken.isNullOrBlank()

    fun saveTokens(
        access: String,
        refresh: String?,
        expiresInSec: Int,
        channelId: String?,
        channelTitle: String?
    ) {
        accessToken = access
        if (!refresh.isNullOrBlank()) refreshToken = refresh
        if (channelId != null) this.channelId = channelId
        if (channelTitle != null) this.channelTitle = channelTitle
        expiresAtSec = System.currentTimeMillis() / 1000 + expiresInSec
        prefs.edit()
            .putString("access", accessToken)
            .putString("refresh", refreshToken)
            .putString("channel_id", this.channelId)
            .putString("channel_title", this.channelTitle)
            .putLong("expires_at", expiresAtSec)
            .apply()
    }

    fun saveChannel(id: String, title: String) {
        channelId = id
        channelTitle = title
        prefs.edit().putString("channel_id", id).putString("channel_title", title).apply()
    }

    fun clear() {
        accessToken = null
        refreshToken = null
        channelId = null
        channelTitle = null
        expiresAtSec = 0L
        prefs.edit().clear().apply()
    }

    /** Access token masih segar (tidak kedaluwarsa dalam 60 detik ke depan)? */
    fun accessTokenFresh(): Boolean =
        !accessToken.isNullOrBlank() && expiresAtSec > System.currentTimeMillis() / 1000 + 60
}
