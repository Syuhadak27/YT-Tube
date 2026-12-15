package com.yttube.data

import com.yttube.BuildConfig
import kotlinx.coroutines.CancellationException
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
 * - search/browse/next memakai konteks klien WEB (respons kaya renderer).
 * - player mencoba beberapa klien berurutan (ANDROID_VR -> ANDROID -> TV ->
 *   TV embedded -> iOS/HLS). Klien ANDROID polos kini sering dibalas 403 oleh
 *   googlevideo karena tanpa PO token, jadi satu klien saja tidak cukup:
 *   tiap klien yang hasilnya ditolak server otomatis dilewati.
 */
class InnertubeClient(private val apiKey: String = BuildConfig.YT_API_KEY) {

    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var visitorData: String? = null

    /** Profil satu klien Innertube untuk endpoint /player. */
    private class PlayerClient(
        val id: String,
        val nameId: Int,
        val version: String,
        val userAgent: String,
        val supportsAuth: Boolean,
        val needsAuth: Boolean,
        val json: JSONObject,
        val embedded: Boolean = false
    )

    private fun baseClient(name: String, version: String) = JSONObject()
        .put("clientName", name)
        .put("clientVersion", version)
        .put("hl", "en")
        .put("gl", "US")
        .put("utcOffsetMinutes", 0)

    private val playerClients: List<PlayerClient> = listOf(
        PlayerClient(
            id = "android_vr", nameId = 28, version = "1.60.19", userAgent = UA_ANDROID_VR,
            supportsAuth = false, needsAuth = false,
            json = baseClient("ANDROID_VR", "1.60.19")
                .put("deviceMake", "Oculus")
                .put("deviceModel", "Quest 3")
                .put("osName", "Android")
                .put("osVersion", "12L")
                .put("androidSdkVersion", 32)
        ),
        PlayerClient(
            id = "android", nameId = 3, version = "20.10.38", userAgent = UA_ANDROID,
            supportsAuth = true, needsAuth = false,
            json = baseClient("ANDROID", "20.10.38")
                .put("osName", "Android")
                .put("osVersion", "11")
                .put("androidSdkVersion", 30)
        ),
        PlayerClient(
            id = "tv", nameId = 7, version = "7.20250120.19.00", userAgent = UA_TV,
            supportsAuth = true, needsAuth = true,
            json = baseClient("TVHTML5", "7.20250120.19.00")
        ),
        PlayerClient(
            id = "tv_embedded", nameId = 85, version = "2.0", userAgent = UA_TV,
            supportsAuth = false, needsAuth = false,
            json = baseClient("TVHTML5_SIMPLY_EMBEDDED_PLAYER", "2.0"),
            embedded = true
        ),
        PlayerClient(
            id = "ios", nameId = 5, version = "20.10.4", userAgent = UA_IOS,
            supportsAuth = false, needsAuth = false,
            json = baseClient("IOS", "20.10.4")
                .put("deviceMake", "Apple")
                .put("deviceModel", "iPhone16,2")
                .put("osName", "iPhone")
                .put("osVersion", "18.3.2.22D82")
        )
    )

    private fun webClient() = JSONObject()
        .put("clientName", "WEB")
        .put("clientVersion", "2.20250105.04.00")
        .put("platform", "DESKTOP")
        .put("hl", "en")
        .put("gl", "US")
        .put("utcOffsetMinutes", 0)

    private suspend fun post(
        path: String,
        body: JSONObject,
        userAgent: String,
        authToken: String? = null,
        client: PlayerClient? = null
    ): JSONObject = withContext(Dispatchers.IO) {
        val keyPart = if (apiKey.isNotBlank()) "key=$apiKey&" else ""
        val builder = Request.Builder()
            .url("https://www.youtube.com/youtubei/v1/$path?${keyPart}prettyPrint=false")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .header("User-Agent", userAgent)
        if (client == null) {
            builder.header("Origin", "https://www.youtube.com")
        } else {
            builder.header("X-YouTube-Client-Name", client.nameId.toString())
            builder.header("X-YouTube-Client-Version", client.version)
        }
        val vd = visitorData
        if (!vd.isNullOrBlank()) builder.header("X-Goog-Visitor-Id", vd)
        if (!authToken.isNullOrBlank()) {
            builder.header("Authorization", "Bearer $authToken")
        }
        http.newCall(builder.build()).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException("HTTP ${response.code}: ${text.take(200)}")
            }
            val json = JSONObject(text)
            if (visitorData.isNullOrBlank()) {
                val found = json.optJSONObject("responseContext")
                    ?.optString("visitorData").orEmpty()
                if (found.isNotBlank()) visitorData = found
            }
            json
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

    /**
     * Ambil stream untuk sebuah video. Klien dicoba berurutan; stream yang
     * ditolak googlevideo (mis. 403) dilewati dan klien berikutnya dicoba.
     * [skipClients] dipakai pemutar untuk meminta klien lain setelah error saat
     * memutar (lihat VideoStreams.client).
     */
    suspend fun player(
        videoId: String,
        authToken: String? = null,
        skipClients: Set<String> = emptySet()
    ): VideoStreams {
        if (visitorData.isNullOrBlank()) {
            // Tarik visitorData dulu; gagal pun tidak masalah.
            runCatching { post("visitor_id", JSONObject().put("context", context(webClient())), WEB_UA) }
        }
        val reasons = LinkedHashSet<String>()
        var fallback: VideoStreams? = null
        for (c in playerClients) {
            if (c.id in skipClients) continue
            if (c.needsAuth && authToken.isNullOrBlank()) continue
            val streams = try {
                requestPlayer(c, videoId, if (c.supportsAuth) authToken else null)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                reasons += (e.message ?: "gagal").take(140)
                continue
            }
            if (fallback == null) fallback = streams
            if (probe(streams)) return streams
            reasons += "${c.id}: stream ditolak server"
        }
        // Semua klien gagal di probe: kembalikan hasil pertama, biar pemutar
        // yang menentukan (probe bisa salah negatif) dan UI bisa ganti klien.
        fallback?.let { return it }
        throw IOException(reasons.joinToString(" • ").ifBlank { "Video tidak bisa diputar" })
    }

    private suspend fun requestPlayer(
        c: PlayerClient,
        videoId: String,
        authToken: String?
    ): VideoStreams {
        val clientJson = JSONObject(c.json.toString())
        val vd = visitorData
        if (!vd.isNullOrBlank()) clientJson.put("visitorData", vd)
        val ctx = JSONObject().put("client", clientJson)
        if (c.embedded) {
            ctx.put("thirdParty", JSONObject().put("embedUrl", "https://www.youtube.com/"))
        }
        val body = JSONObject()
            .put("context", ctx)
            .put("videoId", videoId)
            .put(
                "playbackContext",
                JSONObject().put(
                    "contentPlaybackContext",
                    JSONObject()
                        .put("html5Preference", "HTML5_PREF_WANTS")
                        .put("vis", 0)
                        .put("splay", false)
                )
            )
            .put("racyCheckOk", true)
            .put("contentCheckOk", true)
        val root = post("player", body, c.userAgent, authToken, c)

        val playability = root.optJSONObject("playabilityStatus")
        val status = playability?.optString("status").orEmpty()
        if (status.isNotEmpty() && status != "OK") {
            val reason = playability?.optString("reason")?.takeIf { it.isNotBlank() }
                ?: textOf(
                    playability?.optJSONObject("errorScreen")
                        ?.optJSONObject("playerErrorMessageRenderer")
                        ?.optJSONObject("reason")
                )
                ?: "Video tidak bisa diputar ($status)"
            throw IOException("${c.id}: $reason")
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
                if (f.optString("type") == "FORMAT_STREAM_TYPE_OTF") continue // tidak bisa progresif
                val clen = f.opt("contentLength")?.toString()?.toLongOrNull()
                    ?: CLEN_REGEX.find(url)?.groupValues?.get(1)?.toLongOrNull()
                    ?: 0L
                formats += StreamFormat(
                    itag = f.optInt("itag"),
                    url = url,
                    mimeType = f.optString("mimeType"),
                    codecs = codecsOf(f.optString("mimeType")),
                    bitrate = f.optInt("averageBitrate", f.optInt("bitrate")),
                    width = f.optInt("width"),
                    height = f.optInt("height"),
                    contentLength = clen,
                    isDefaultAudio = f.optJSONObject("audioTrack")
                        ?.optBoolean("audioIsDefault", true) ?: true
                )
            }
        }
        val hls = streaming.optString("hlsManifestUrl").takeIf { it.isNotBlank() }
        if (formats.isEmpty() && hls == null) {
            throw IOException("${c.id}: tidak ada stream yang bisa diputar")
        }
        return VideoStreams(
            videoId = videoId,
            title = details.optString("title"),
            author = details.optString("author"),
            description = details.optString("shortDescription"),
            channelId = details.optString("channelId"),
            formats = formats,
            isLive = details.optBoolean("isLive"),
            client = c.id,
            userAgent = c.userAgent,
            hlsUrl = hls
        )
    }

    /**
     * Uji cepat apakah server mau melayani stream ini (range terbatas, UA
     * klien yang sama). Error jaringan dianggap lolos; hanya penolakan HTTP
     * yang membuat klien dilewati.
     */
    private suspend fun probe(s: VideoStreams): Boolean = withContext(Dispatchers.IO) {
        val target = s.formats.firstOrNull { it.isAudio() }?.url
            ?: s.formats.firstOrNull()?.url
        val url = target ?: s.hlsUrl ?: return@withContext true
        runCatching {
            val b = Request.Builder().url(url).header("User-Agent", s.userAgent)
            if (target != null) b.header("Range", "bytes=0-1023")
            http.newCall(b.build()).execute().use { it.code == 200 || it.code == 206 }
        }.getOrDefault(true)
    }

    /** `audio/mp4; codecs="mp4a.40.2"` -> `mp4a.40.2`; mimeType tanpa codecs -> "". */
    private fun codecsOf(mimeType: String): String =
        Regex("""codecs="([^"]*)"""").find(mimeType)?.groupValues?.get(1).orEmpty()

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
        private val CLEN_REGEX = Regex("""[?&]clen=(\d+)""")
        private const val WEB_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/131.0 Safari/537.36"
        private const val UA_ANDROID_VR =
            "com.google.android.apps.youtube.vr.oculus/1.60.19 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip"
        private const val UA_ANDROID =
            "com.google.android.youtube/20.10.38 (Linux; U; Android 11) gzip"
        private const val UA_IOS =
            "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)"
        private const val UA_TV =
            "Mozilla/5.0 (ChromiumStylePlatform) Cobalt/Version"
    }
}
