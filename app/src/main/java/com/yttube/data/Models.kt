package com.yttube.data

/** Satu item video dari hasil search/feed/channel/up-next. */
data class VideoItem(
    val id: String,
    val title: String,
    val author: String = "",
    val thumbUrl: String = "",
    val durationText: String = "",
    val viewsText: String = ""
)

/** Referensi channel untuk subscribe lokal. */
data class ChannelRef(
    val id: String,
    val name: String
)

/** Satu format stream adaptif dari respons player. */
data class StreamFormat(
    val itag: Int,
    val url: String,
    val mimeType: String,
    val codecs: String,
    val bitrate: Int,
    val width: Int,
    val height: Int,
    val contentLength: Long
) {
    fun isAudio(): Boolean = mimeType.startsWith("audio/")
    fun isVideo(): Boolean = mimeType.startsWith("video/")

    val qualityLabel: String
        get() = if (isVideo()) {
            val kind = mimeType.substringAfter("/").substringBefore(";")
            "${height}p $kind"
        } else {
            "Audio ${bitrate / 1000} kbps"
        }
}

/** Semua stream yang bisa dimainkan dari satu video. */
data class VideoStreams(
    val videoId: String,
    val title: String,
    val author: String,
    val description: String,
    val channelId: String,
    val formats: List<StreamFormat>,
    val isLive: Boolean
) {
    /** Audio terbaik; utamakan mp4a (paling kompatibel untuk mux/download). */
    fun bestAudio(): StreamFormat? = formats
        .filter { it.isAudio() }
        .sortedWith(
            compareByDescending<StreamFormat> { it.codecs.contains("mp4a") }
                .thenByDescending { it.bitrate }
        )
        .firstOrNull()

    /** Video terbaik: resolusi tertinggi, utamakan avc1/mp4. */
    fun bestVideo(): StreamFormat? = formats
        .filter { it.isVideo() }
        .sortedWith(
            compareByDescending<StreamFormat> { it.height }
                .thenByDescending { it.codecs.contains("avc1") }
                .thenByDescending { it.bitrate }
        )
        .firstOrNull()

    fun videoByItag(itag: Int): StreamFormat? =
        formats.firstOrNull { it.itag == itag && it.isVideo() }

    fun audioFormats(): List<StreamFormat> =
        formats.filter { it.isAudio() }.sortedByDescending { it.bitrate }

    fun videoFormats(): List<StreamFormat> = formats
        .filter { it.isVideo() }
        .sortedByDescending { it.height }
}
