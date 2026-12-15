package com.yttube.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Hasil unduhan yang tersimpan di galeri (MediaStore) atau folder app. */
data class DownloadItem(
    val videoId: String,
    val title: String,
    val author: String,
    val fileName: String,
    val kind: String, // "audio" | "video"
    val uriString: String
)

/** Semua data personal mode lokal (tanpa akun): like, history, subscribe, unduhan. */
data class Library(
    val liked: List<VideoItem> = emptyList(),
    val history: List<VideoItem> = emptyList(),
    val subscriptions: List<ChannelRef> = emptyList(),
    val downloads: List<DownloadItem> = emptyList()
)

/**
 * Penyimpanan lokal berdikari: satu file JSON di filesDir.
 * Tanpa server, tanpa akun — data hanya hidup di HP pengguna.
 */
class LibraryStore(context: Context) {

    private val file = File(context.filesDir, "yttube_library.json")

    var library: Library by mutableStateOf(load())
        private set

    @Synchronized
    fun update(transform: (Library) -> Library) {
        library = transform(library)
        save()
    }

    fun isLiked(videoId: String): Boolean = library.liked.any { it.id == videoId }

    fun isSubscribed(channelId: String): Boolean =
        library.subscriptions.any { it.id == channelId }

    fun toggleLike(item: VideoItem) = update { lib ->
        lib.copy(
            liked = if (lib.liked.any { it.id == item.id }) {
                lib.liked.filterNot { it.id == item.id }
            } else {
                listOf(item) + lib.liked
            }
        )
    }

    fun recordHistory(item: VideoItem) = update { lib ->
        lib.copy(history = (listOf(item) + lib.history.filterNot { it.id == item.id }).take(100))
    }

    fun clearHistory() = update { it.copy(history = emptyList()) }

    fun toggleSubscription(channel: ChannelRef) = update { lib ->
        lib.copy(
            subscriptions = if (lib.subscriptions.any { it.id == channel.id }) {
                lib.subscriptions.filterNot { it.id == channel.id }
            } else {
                listOf(channel) + lib.subscriptions
            }
        )
    }

    fun addDownload(item: DownloadItem) = update { lib ->
        lib.copy(downloads = listOf(item) + lib.downloads.filterNot { it.uriString == item.uriString })
    }

    fun removeDownload(uriString: String) = update { lib ->
        lib.copy(downloads = lib.downloads.filterNot { it.uriString == uriString })
    }

    // ------------------------------------------------------------------ io

    private fun load(): Library {
        return try {
            if (!file.exists()) return Library()
            val root = JSONObject(file.readText())
            Library(
                liked = root.optJSONArray("liked").toVideos(),
                history = root.optJSONArray("history").toVideos(),
                subscriptions = root.optJSONArray("subs").toChannels(),
                downloads = root.optJSONArray("downloads").toDownloads()
            )
        } catch (_: Exception) {
            Library()
        }
    }

    @Synchronized
    private fun save() {
        try {
            val root = JSONObject()
                .put("liked", JSONArray().apply { library.liked.forEach { put(it.toJson()) } })
                .put("history", JSONArray().apply { library.history.forEach { put(it.toJson()) } })
                .put("subs", JSONArray().apply {
                    library.subscriptions.forEach {
                        put(JSONObject().put("id", it.id).put("name", it.name))
                    }
                })
                .put("downloads", JSONArray().apply {
                    library.downloads.forEach {
                        put(
                            JSONObject()
                                .put("videoId", it.videoId).put("title", it.title)
                                .put("author", it.author).put("fileName", it.fileName)
                                .put("kind", it.kind).put("uri", it.uriString)
                        )
                    }
                })
            val tmp = File(file.parentFile, "yttube_library.json.tmp")
            tmp.writeText(root.toString())
            tmp.renameTo(file)
        } catch (_: Exception) {
            // Penyimpanan gagal tidak boleh menjatuhkan pemutaran.
        }
    }

    private fun VideoItem.toJson() = JSONObject()
        .put("id", id).put("title", title).put("author", author)
        .put("thumb", thumbUrl).put("dur", durationText).put("views", viewsText)

    private fun JSONArray?.toVideos(): List<VideoItem> {
        if (this == null) return emptyList()
        return List(length()) { i ->
            val o = optJSONObject(i) ?: JSONObject()
            VideoItem(
                id = o.optString("id"), title = o.optString("title"),
                author = o.optString("author"), thumbUrl = o.optString("thumb"),
                durationText = o.optString("dur"), viewsText = o.optString("views")
            )
        }.filter { it.id.isNotBlank() }
    }

    private fun JSONArray?.toChannels(): List<ChannelRef> {
        if (this == null) return emptyList()
        return List(length()) { i ->
            val o = optJSONObject(i) ?: JSONObject()
            ChannelRef(o.optString("id"), o.optString("name"))
        }.filter { it.id.isNotBlank() }
    }

    private fun JSONArray?.toDownloads(): List<DownloadItem> {
        if (this == null) return emptyList()
        return List(length()) { i ->
            val o = optJSONObject(i) ?: JSONObject()
            DownloadItem(
                videoId = o.optString("videoId"), title = o.optString("title"),
                author = o.optString("author"), fileName = o.optString("fileName"),
                kind = o.optString("kind"), uriString = o.optString("uri")
            )
        }.filter { it.uriString.isNotBlank() }
    }
}
