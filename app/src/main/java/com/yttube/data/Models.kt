package com.yttube.data

import android.media.MediaCodecList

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
    val contentLength: Long,
    /** False untuk track audio dubbing/terjemahan; true untuk audio asli. */
    val isDefaultAudio: Boolean = true
) {
    fun isAudio(): Boolean = mimeType.startsWith("audio/")
    fun isVideo(): Boolean = mimeType.startsWith("video/")

    /** Format gabungan (video+audio dalam satu file), mis. itag 18 / 22. */
    fun isMuxed(): Boolean = isVideo() && codecs.contains(",")

    val qualityLabel: String
        get() = if (isVideo()) {
            val kind = mimeType.substringAfter("/").substringBefore(";")
            "${height}p $kind"
        } else {
            "Audio ${bitrate / 1000} kbps"
        }
}

/** Cek decoder perangkat agar tidak memilih codec yang tidak bisa diputar. */
object CodecSupport {
    private val decoders: Set<String> by lazy {
        runCatching {
            MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
                .filter { !it.isEncoder }
                .flatMap { it.supportedTypes.toList() }
                .map { it.lowercase() }
                .toSet()
        }.getOrDefault(emptySet())
    }

    fun supports(f: StreamFormat): Boolean {
        val c = f.codecs.lowercase().trim()
        val mime = when {
            c.startsWith("avc1") -> "video/avc"
            c.startsWith("vp09") || c.startsWith("vp9") -> "video/x-vnd.on2.vp9"
            c.startsWith("av01") -> "video/av01"
            c.startsWith("hev1") || c.startsWith("hvc1") -> "video/hevc"
            c.startsWith("mp4a") -> "audio/mp4a-latm"
            c.startsWith("opus") -> "audio/opus"
            else -> return true
        }
        return decoders.isEmpty() || mime in decoders
    }

    /** Urutan preferensi codec video: H.264 > VP9 > AV1 > lainnya. */
    fun videoRank(f: StreamFormat): Int {
        val c = f.codecs.lowercase()
        return when {
            c.startsWith("avc1") -> 3
            c.startsWith("vp09") || c.startsWith("vp9") -> 2
            c.startsWith("av01") -> 1
            else -> 0
        }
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
    val isLive: Boolean,
    /** Nama klien Innertube yang menghasilkan stream ini (untuk fallback). */
    val client: String = "",
    /** User-Agent yang HARUS dipakai saat mengunduh stream ini. */
    val userAgent: String = "",
    /** Manifest HLS (live stream atau cadangan bila tidak ada format adaptif). */
    val hlsUrl: String? = null
) {
    /** Audio terbaik; utamakan audio asli + mp4a (paling kompatibel untuk mux/download). */
    fun bestAudio(): StreamFormat? {
        val all = formats.filter { it.isAudio() }
        val playable = all.filter { CodecSupport.supports(it) }.ifEmpty { all }
        return playable
            .sortedWith(
                compareByDescending<StreamFormat> { it.isDefaultAudio }
                    .thenByDescending { it.codecs.contains("mp4a") }
                    .thenByDescending { it.bitrate }
            )
            .firstOrNull()
    }

    /**
     * Video terbaik yang bisa didekode perangkat: resolusi tertinggi (dibatasi
     * [maxHeight] bila ada yang lebih rendah), utamakan track terpisah, lalu H.264.
     */
    fun bestVideo(maxHeight: Int = DEFAULT_MAX_HEIGHT): StreamFormat? {
        val all = formats.filter { it.isVideo() }
        val playable = all.filter { CodecSupport.supports(it) }.ifEmpty { all }
        val capped = playable.filter { it.height <= maxHeight }.ifEmpty { playable }
        return capped
            .sortedWith(
                compareByDescending<StreamFormat> { it.height }
                    .thenBy { it.isMuxed() }
                    .thenByDescending { CodecSupport.videoRank(it) }
                    .thenByDescending { it.bitrate }
            )
            .firstOrNull()
    }

    /** Video MP4/H.264 terbaik untuk diunduh (bisa digabung MediaMuxer). */
    fun bestMp4Video(maxHeight: Int = DEFAULT_MAX_HEIGHT): StreamFormat? {
        val mp4 = formats.filter {
            it.isVideo() && it.mimeType.startsWith("video/mp4") && it.codecs.startsWith("avc1")
        }
        val capped = mp4.filter { it.height <= maxHeight }.ifEmpty { mp4 }
        return capped
            .sortedWith(
                compareBy<StreamFormat> { it.isMuxed() }
                    .thenByDescending { it.height }
                    .thenByDescending { it.bitrate }
            )
            .firstOrNull()
    }

    fun videoByItag(itag: Int): StreamFormat? =
        formats.firstOrNull { it.itag == itag && it.isVideo() }

    fun audioFormats(): List<StreamFormat> =
        formats.filter { it.isAudio() }.sortedByDescending { it.bitrate }

    fun videoFormats(): List<StreamFormat> {
        val all = formats.filter { it.isVideo() }
        return all.filter { CodecSupport.supports(it) }.ifEmpty { all }
            .sortedWith(
                compareByDescending<StreamFormat> { it.height }
                    .thenByDescending { CodecSupport.videoRank(it) }
                    .thenByDescending { it.bitrate }
            )
    }

    companion object {
        /** Batas default agar hemat kuota/baterai; kualitas lebih tinggi tetap bisa dipilih manual. */
        const val DEFAULT_MAX_HEIGHT = 1080
    }
}
