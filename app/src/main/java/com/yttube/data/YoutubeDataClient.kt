package com.yttube.data

import com.yttube.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Kode aktivasi dari alur login device-code (gaya YouTube di TV/Android). */
data class DeviceCode(
    val deviceCode: String,
    val userCode: String,
    val verificationUrl: String,
    val expiresIn: Int,
    val interval: Int
)

data class OAuthTokens(
    val accessToken: String,
    val refreshToken: String?,
    val expiresIn: Int
)

data class PlaylistRef(
    val id: String,
    val title: String,
    val itemCount: Int = 0
)

/** Subscription dari akun: id entri subscription + channel-nya. */
data class RemoteSubscription(
    val id: String,
    val channel: ChannelRef
)

class OAuthException(val oauthError: String) : Exception(oauthError)

/**
 * Klien OAuth2 device-code + YouTube Data API v3, ditulis sendiri.
 *
 * Alur login mengikuti YouTube di Android TV:
 * 1) minta kode (device/code) → tampilkan user_code ke pengguna,
 * 2) pengguna memasukkan kode di https://www.google.com/device,
 * 3) aplikasi polling token sampai disetujui, lalu menyimpan
 *    access+refresh token secara lokal.
 * Scope penuh `youtube` memungkinkan baca (subscriptions, liked,
 * watch later, playlist) dan tulis (like, subscribe, simpan ke playlist)
 * langsung lewat Data API resmi.
 */
class YoutubeDataClient(
    private val account: AccountStore,
    private val clientId: String = BuildConfig.YT_OAUTH_CLIENT_ID,
    private val clientSecret: String = BuildConfig.YT_OAUTH_CLIENT_SECRET
) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    private val configured: Boolean get() = clientId.isNotBlank() && clientSecret.isNotBlank()

    // ------------------------------------------------------------ device flow

    suspend fun requestDeviceCode(): DeviceCode = withContext(Dispatchers.IO) {
        check(configured) { "Kredensial OAuth belum dikonfigurasi pada build ini" }
        val body = FormBody.Builder()
            .add("client_id", clientId)
            .add("scope", SCOPE)
            .build()
        val request = Request.Builder()
            .url("https://oauth2.googleapis.com/device/code")
            .post(body)
            .build()
        val root = executeJson(request)
        DeviceCode(
            deviceCode = root.optString("device_code"),
            userCode = root.optString("user_code"),
            verificationUrl = root.optString("verification_url")
                .ifBlank { "https://www.google.com/device" },
            expiresIn = root.optInt("expires_in", 1800),
            interval = root.optInt("interval", 5)
        )
    }

    /**
     * Satu kali polling token. Melempar OAuthException("authorization_pending")
     * / ("slow_down") selagi menunggu persetujuan pengguna.
     */
    suspend fun pollTokenOnce(deviceCode: String): OAuthTokens =
        withContext(Dispatchers.IO) { fetchTokens(deviceFlowBody(deviceCode)) }

    suspend fun refreshTokens() {
        val refresh = account.refreshToken ?: throw IOException("Tidak ada refresh token")
        val tokens = withContext(Dispatchers.IO) {
            fetchTokens(
                FormBody.Builder()
                    .add("client_id", clientId)
                    .add("client_secret", clientSecret)
                    .add("refresh_token", refresh)
                    .add("grant_type", "refresh_token")
                    .build()
            )
        }
        account.saveTokens(tokens.accessToken, tokens.refreshToken, tokens.expiresIn, null, null)
    }

    suspend fun revoke() {
        val token = account.refreshToken ?: account.accessToken ?: return
        withContext(Dispatchers.IO) {
            try {
                val body = FormBody.Builder().add("token", token).build()
                val request = Request.Builder()
                    .url("https://oauth2.googleapis.com/revoke")
                    .post(body)
                    .build()
                http.newCall(request).execute().close()
            } catch (e: Exception) {
                // Revoke best-effort; sesi lokal tetap dibersihkan pemanggil.
            }
        }
    }

    /** Selesaikan login setelah token diterima: simpan + ambil identitas channel. */
    suspend fun finishLogin(tokens: OAuthTokens) {
        account.saveTokens(tokens.accessToken, tokens.refreshToken, tokens.expiresIn, null, null)
        val me = myChannel()
        if (me != null) {
            account.saveChannel(me.id, me.name)
        }
    }

    private fun deviceFlowBody(deviceCode: String) = FormBody.Builder()
        .add("client_id", clientId)
        .add("client_secret", clientSecret)
        .add("device_code", deviceCode)
        .add("grant_type", "urn:ietf:params:oauth:grant-type:device_code")
        .build()

    private fun fetchTokens(body: FormBody): OAuthTokens {
        val request = Request.Builder()
            .url("https://oauth2.googleapis.com/token")
            .post(body)
            .build()
        http.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            val root = runCatching { JSONObject(text) }.getOrDefault(JSONObject())
            if (!response.isSuccessful || root.has("error")) {
                throw OAuthException(root.optString("error", "token_error"))
            }
            return OAuthTokens(
                accessToken = root.optString("access_token"),
                refreshToken = root.optString("refresh_token")
                    .takeIf { it.isNotBlank() },
                expiresIn = root.optInt("expires_in", 3600)
            )
        }
    }

    // --------------------------------------------------------------- Data API

    suspend fun myChannel(): ChannelRef? {
        val root = apiGet("channels?part=snippet,contentDetails&mine=true")
        val item = root.optJSONArray("items")?.optJSONObject(0) ?: return null
        return ChannelRef(
            id = item.optString("id"),
            name = item.optJSONObject("snippet")?.optString("title").orEmpty()
        )
    }

    suspend fun subscriptions(): List<RemoteSubscription> {
        val out = mutableListOf<RemoteSubscription>()
        var pageToken: String? = null
        var pages = 0
        do {
            val root = apiGet(
                "subscriptions?part=snippet&mine=true&maxResults=50" +
                    (pageToken?.let { "&pageToken=$it" } ?: "")
            )
            val items = root.optJSONArray("items")
            if (items != null) {
                for (i in 0 until items.length()) {
                    val item = items.optJSONObject(i) ?: continue
                    val snippet = item.optJSONObject("snippet") ?: continue
                    val res = snippet.optJSONObject("resourceId") ?: continue
                    out += RemoteSubscription(
                        id = item.optString("id"),
                        channel = ChannelRef(
                            id = res.optString("channelId"),
                            name = snippet.optString("title")
                        )
                    )
                }
            }
            pageToken = root.optString("nextPageToken").takeIf { it.isNotBlank() }
            pages++
        } while (pageToken != null && pages < 5)
        return out
    }

    suspend fun playlists(): List<PlaylistRef> {
        val out = mutableListOf<PlaylistRef>()
        var pageToken: String? = null
        var pages = 0
        do {
            val root = apiGet(
                "playlists?part=snippet,contentDetails&mine=true&maxResults=50" +
                    (pageToken?.let { "&pageToken=$it" } ?: "")
            )
            val items = root.optJSONArray("items")
            if (items != null) {
                for (i in 0 until items.length()) {
                    val item = items.optJSONObject(i) ?: continue
                    out += PlaylistRef(
                        id = item.optString("id"),
                        title = item.optJSONObject("snippet")?.optString("title").orEmpty(),
                        itemCount = item.optJSONObject("contentDetails")?.optInt("itemCount") ?: 0
                    )
                }
            }
            pageToken = root.optString("nextPageToken").takeIf { it.isNotBlank() }
            pages++
        } while (pageToken != null && pages < 5)
        return out
    }

    suspend fun playlistItems(playlistId: String): List<VideoItem> {
        val out = mutableListOf<VideoItem>()
        var pageToken: String? = null
        var pages = 0
        do {
            val root = apiGet(
                "playlistItems?part=snippet&playlistId=$playlistId&maxResults=50" +
                    (pageToken?.let { "&pageToken=$it" } ?: "")
            )
            val items = root.optJSONArray("items")
            if (items != null) {
                for (i in 0 until items.length()) {
                    val snippet = items.optJSONObject(i)?.optJSONObject("snippet") ?: continue
                    val res = snippet.optJSONObject("resourceId") ?: continue
                    val thumbs = snippet.optJSONObject("thumbnails")
                    val thumb = thumbs?.optJSONObject("high")?.optString("url")
                        ?.takeIf { it.isNotBlank() }
                        ?: thumbs?.optJSONObject("medium")?.optString("url").orEmpty()
                    out += VideoItem(
                        id = res.optString("videoId"),
                        title = snippet.optString("title"),
                        author = snippet.optString("channelTitle"),
                        thumbUrl = thumb
                    )
                }
            }
            pageToken = root.optString("nextPageToken").takeIf { it.isNotBlank() }
            pages++
        } while (pageToken != null && pages < 5)
        return out.filter { it.id.isNotBlank() }.distinctBy { it.id }
    }

    /** Rating akun ini untuk satu video: "like" | "dislike" | "none". */
    suspend fun videoRating(videoId: String): String {
        val root = apiGet("videos/getRating?id=$videoId")
        val item = root.optJSONArray("items")?.optJSONObject(0) ?: return "none"
        return item.optJSONObject("contentDetails")?.optString("rating")?.takeIf { it.isNotBlank() }
            ?: item.optString("rating").takeIf { it.isNotBlank() }
            ?: "none"
    }

    suspend fun rate(videoId: String, rating: String) {
        apiCall("POST", "videos/rate?id=$videoId&rating=$rating", null)
    }

    suspend fun subscribe(channelId: String) {
        val body = JSONObject().put(
            "snippet",
            JSONObject().put(
                "resourceId",
                JSONObject().put("kind", "youtube#channel").put("channelId", channelId)
            )
        )
        apiCall("POST", "subscriptions?part=snippet", body)
    }

    suspend fun unsubscribe(subscriptionId: String) {
        apiCall("DELETE", "subscriptions?id=$subscriptionId", null)
    }

    suspend fun addToPlaylist(playlistId: String, videoId: String) {
        val body = JSONObject().put(
            "snippet",
            JSONObject()
                .put("playlistId", playlistId)
                .put(
                    "resourceId",
                    JSONObject().put("kind", "youtube#video").put("videoId", videoId)
                )
        )
        apiCall("POST", "playlistItems?part=snippet", body)
    }

    // ---------------------------------------------------------------- helpers

    private suspend fun validAccessToken(): String {
        if (account.accessTokenFresh()) return account.accessToken.orEmpty()
        refreshTokens()
        return account.accessToken.orEmpty()
    }

    private suspend fun apiGet(pathAndQuery: String): JSONObject =
        apiCall("GET", pathAndQuery, null)

    private suspend fun apiCall(
        method: String,
        pathAndQuery: String,
        body: JSONObject?
    ): JSONObject = withContext(Dispatchers.IO) {
        val url = "https://www.googleapis.com/youtube/v3/$pathAndQuery"
        fun buildRequest(token: String): Request {
            val builder = Request.Builder().url(url).header("Authorization", "Bearer $token")
            when (method) {
                "POST" -> builder.post(
                    (body?.toString() ?: "").toRequestBody("application/json".toMediaType())
                )
                "DELETE" -> builder.delete()
                else -> builder.get()
            }
            return builder.build()
        }

        var response = http.newCall(buildRequest(validAccessToken())).execute()
        if (response.code == 401) {
            response.close()
            refreshTokens()
            response = http.newCall(buildRequest(account.accessToken.orEmpty())).execute()
        }
        response.use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful && resp.code != 204) {
                throw IOException("HTTP ${resp.code}: ${text.take(300)}")
            }
            if (text.isBlank()) JSONObject() else JSONObject(text)
        }
    }

    private fun executeJson(request: Request): JSONObject {
        http.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}: ${text.take(200)}")
            return JSONObject(text)
        }
    }

    companion object {
        private const val SCOPE = "https://www.googleapis.com/auth/youtube"
    }
}
