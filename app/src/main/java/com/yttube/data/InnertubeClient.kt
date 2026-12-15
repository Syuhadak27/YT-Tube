package com.yttube.data

import com.yttube.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Client Innertube versi YT Tube (ditulis sendiri, tanpa library extractor).
 *
 * Strategi endpoint (diverifikasi empiris):
 * - search/browse/next memakai konteks klien WEB (respons kaya renderer).
 * - player memakai konteks klien ANDROID (format adaptif berisi URL langsung,
 *   tanpa perlu decipher signature dari JavaScript player).
 */
class InnertubeClient(private val apiKey: String = BuildConfig.YT_API_KEY) {

    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    private fun webClient() = JSONObject()
        .put("clientName", "WEB")
        .put("clientVersion", "2.20250105.04.00")
        .put("platform", "DESKTOP")
        .put("hl", "en")
        .put("gl", "US")
        .put("utcOffsetMinutes", 0)

    private fun androidClient() = JSONObject()
        .put("clientName", "ANDROID")
        .put("clientVersion", "20.02.37")
        .put("deviceMake", "Google")
        .put("deviceModel", "Pixel 8")
        .put("androidSdkVersion", 35)
        .put("hl", "en")
        .put("gl", "US")
        .put("utcOffsetMinutes", 0)

    private suspend fun post(
        path: String,
        body: JSONObject,
        userAgent: String,
        authToken: String? = null
    ): JSONObject = withContext(Dispatchers.IO) {
        val builder = Request.Builder()
            .url("https://www.youtube.com/youtubei/v1/$path?key=$apiKey&prettyPrint=false")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .header("User-Agent", userAgent)
            .header("Origin", "https://www.youtube.com")
        if (!authToken.isNullOrBlank()) {
            builder.header("Authorization", "Bearer $authToken")
        }
        val request = builder.build()
        http.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException("HTTP ${response.code}: ${text.take(200)}")
            }
            JSONObject(text)
        }
    }

    private fun context(client: JSONObject) = JSONObject().put("client", client)

    suspend fun search(query: String): List<VideoItem> {
        val body = JSONObject()
            .put("context", context(webClient()))
            .put("query", query)
        return collectVideos(post("search", body, WEB_UA))
    }

    suspend fun home(): List<VideoItem> {
        // Tanpa login, browse FEwhat_to_watch di WEB bisa mengembalikan shell
        // kosong (200 tanpa item). Coba browse dulu; bila kosong, susun feed
        // dari pencarian topik yang selalu tersedia untuk logged-out.
        val fromBrowse = runCatching {
            val body = JSONObject()
                .put("context", context(webClient()))
                .put("browseId", "FEwhat_to_watch")
            collectVideos(post("browse", body, WEB_UA))
        }.getOrDefault(emptyList())
        if (fromBrowse.isNotEmpty()) return fromBrowse

        val merged = LinkedHashMap<String, VideoItem>()
        for (q in listOf("trending Indonesia hari ini", "musik terbaru 2026", "berita terbaru hari ini")) {
            runCatching { search(q) }.getOrDefault(emptyList())
                .take(8)
                .forEach { merged.putIfAbsent(it.id, it) }
        }
        return merged.values.toList()
    }

    suspend fun channel(channelId: String): List<VideoItem> {
        val body = JSONObject()
            .put("context", context(webClient()))
            .put("browseId", channelId)
        return collectVideos(post("browse", body, WEB_UA))
    }

    suspend fun next(videoId: String): List<VideoItem> {
        val body = JSONObject()
            .put("context", context(webClient()))
            .put("videoId", videoId)
        return runCatching { collectVideos(post("next", body, WEB_UA)) }
            .getOrDefault(emptyList())
    }

    /** Feed terpersonalisasi akun (FEhistory, FEsubscriptions, ...) via Bearer token. */
    suspend fun browseFeed(browseId: String, authToken: String?): List<VideoItem> {
        val body = JSONObject()
            .put("context", context(webClient()))
            .put("browseId", browseId)
        return collectVideos(post("browse", body, WEB_UA, authToken))
    }

    /** Ambil daftar format stream (URL langsung) untuk sebuah video. */
    suspend fun player(videoId: String, authToken: String? = null): VideoStreams {
        val body = JSONObject()
            .put("context", context(androidClient()))
            .put("videoId", videoId)
            .put(
                "playbackContext",
                JSONObject().put(
                    "contentPlaybackContext",
                    JSONObject().put("vis", 0).put("splay", false)
                )
            )
            .put("racyCheckOk", true)
            .put("contentCheckOk", true)
        val root = post("player", body, ANDROID_UA, authToken)

        val playability = root.optJSONObject("playabilityStatus")
        val status = playability?.optString("status").orEmpty()
        if (status.isNotEmpty() && status != "OK") {
            val reason = textOf(playability?.optJSONObject("reason"))
                ?: "Video tidak bisa diputar ($status)"
            throw IOException(reason)
        }

        val details = root.optJSONObject("videoDetails") ?: JSONObject()
        val streaming = root.optJSONObject("streamingData") ?: JSONObject()
        val formats = mutableListOf<StreamFormat>()
        for (key in listOf("formats", "adaptiveFormats")) {
            val arr: JSONArray = streaming.optJSONArray(key) ?: continue
            for (i in 0 until arr.length()) {
                val f = arr.optJSONObject(i) ?: continue
                val url = f.optString("url")
                if (url.isBlank()) continue // format cipher (butuh decipher) dilewati
                formats += StreamFormat(
                    itag = f.optInt("itag"),
                    url = url,
                    mimeType = f.optString("mimeType"),
                    codecs = f.optString("codecs"),
                    bitrate = f.optInt("averageBitrate", f.optInt("bitrate")),
                    width = f.optInt("width"),
                    height = f.optInt("height"),
                    contentLength = f.opt("contentLength")?.toString()?.toLongOrNull() ?: 0L
                )
            }
        }
        return VideoStreams(
            videoId = videoId,
            title = details.optString("title"),
            author = details.optString("author"),
            description = details.optString("shortDescription"),
            channelId = details.optString("channelId"),
            formats = formats,
            isLive = details.optBoolean("isLiveContent")
        )
    }

    // ------------------------------------------------------------------ parsing

    private fun collectVideos(root: JSONObject): List<VideoItem> {
        val found = LinkedHashMap<String, VideoItem>()
        fun put(item: VideoItem?) {
            if (item != null && item.id.isNotBlank()) found.putIfAbsent(item.id, item)
        }
        fun walk(node: Any?) {
            when (node) {
                is JSONObject -> {
                    node.optJSONObject("videoRenderer")?.let { put(fromVideo(it)) }
                    node.optJSONObject("compactVideoRenderer")?.let { put(fromVideo(it)) }
                    node.optJSONObject("gridVideoRenderer")?.let { put(fromVideo(it)) }
                    node.optJSONObject("lockupViewModel")?.let { put(fromLockup(it)) }
                    val keys = node.keys()
                    while (keys.hasNext()) walk(node.opt(keys.next()))
                }
                is JSONArray -> for (i in 0 until node.length()) walk(node.opt(i))
            }
        }
        walk(root)
        return found.values.toList()
    }

    private fun fromVideo(v: JSONObject): VideoItem? {
        val id = v.optString("videoId")
        if (id.isBlank()) return null
        var duration = v.optJSONObject("lengthText")?.optString("simpleText").orEmpty()
        if (duration.isBlank()) {
            // gridVideoRenderer: durasi ada di thumbnail overlay.
            val overlays = v.optJSONArray("thumbnailOverlays")
            if (overlays != null) {
                for (i in 0 until overlays.length()) {
                    val t = overlays.optJSONObject(i)
                        ?.optJSONObject("thumbnailOverlayTimeStatusRenderer")
                        ?.optJSONObject("text")?.optString("simpleText")
                    if (!t.isNullOrBlank()) { duration = t; break }
                }
            }
        }
        return VideoItem(
            id = id,
            title = textOf(v.optJSONObject("title")) ?: id,
            author = textOf(v.optJSONObject("shortBylineText"))
                ?: textOf(v.optJSONObject("longBylineText"))
                ?: textOf(v.optJSONObject("owner"))
                ?: "",
            thumbUrl = thumbOf(v.optJSONObject("thumbnail")) ?: "",
            durationText = duration,
            viewsText = textOf(v.optJSONObject("viewCountText"))
                ?: v.optJSONObject("publishedTimeText")?.optString("simpleText").orEmpty()
        )
    }

    private fun fromLockup(v: JSONObject): VideoItem? {
        val id = v.optString("contentId")
        if (id.isBlank()) return null
        val meta = v.optJSONObject("metadata")?.optJSONObject("lockupMetadataViewModel")
        val title = meta?.optJSONObject("title")?.optString("content").orEmpty()
        val metaText = meta?.optJSONObject("metadata")?.optString("content").orEmpty()
        val parts = metaText.split("•").map { it.trim() }.filter { it.isNotEmpty() }
        val duration = parts.firstOrNull { Regex("""\d+:\d{2}(:\d{2})?""").matches(it) }.orEmpty()
        val views = parts.filter { it != duration }.joinToString(" • ")
        return VideoItem(
            id = id,
            title = title.ifBlank { id },
            author = parts.firstOrNull().orEmpty(),
            thumbUrl = thumbOf(v.optJSONObject("image")) ?: "",
            durationText = duration,
            viewsText = views
        )
    }

    /** Ambil teks dari node runs/simpleText/content. */
    private fun textOf(node: JSONObject?): String? {
        if (node == null) return null
        node.optString("simpleText").takeIf { it.isNotBlank() }?.let { return it }
        node.optString("content").takeIf { it.isNotBlank() }?.let { return it }
        val runs = node.optJSONArray("runs") ?: return null
        val sb = StringBuilder()
        for (i in 0 until runs.length()) sb.append(runs.optJSONObject(i)?.optString("text").orEmpty())
        return sb.toString().ifBlank { null }
    }

    /** URL thumbnail terbesar dari thumbnails[] atau sources[] (lockup). */
    private fun thumbOf(node: JSONObject?): String? {
        if (node == null) return null
        val arr = node.optJSONArray("thumbnails") ?: node.optJSONArray("sources")
            ?: return null
        var best: String? = null
        for (i in 0 until arr.length()) {
            val url = arr.optJSONObject(i)?.optString("url").orEmpty()
            if (url.isBlank()) continue
            if (url.contains("maxres")) return url
            best = url
        }
        return best
    }

    companion object {
        private const val WEB_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/131.0 Safari/537.36"
        private const val ANDROID_UA =
            "com.google.android.youtube/20.02.37 (Linux; U; Android 15) gzip"
    }
}
