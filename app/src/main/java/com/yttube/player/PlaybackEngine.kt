package com.yttube.player

import android.content.Context
import android.net.Uri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import com.yttube.data.StreamFormat
import com.yttube.data.VideoStreams
import java.io.File

/**
 * Mesin player tunggal (satu ExoPlayer per proses). UI dan service memakai
 * instance yang sama: layar video menempelkan PlayerView ke player ini,
 * sedangkan PlaybackService memasangkannya ke MediaSession untuk diputar
 * di background. Tidak ada player kedua.
 */
object PlaybackEngine {

    private const val FALLBACK_UA =
        "com.google.android.youtube/20.10.38 (Linux; U; Android 11) gzip"

    @Volatile
    private var exo: ExoPlayer? = null

    @Volatile
    var audioOnly: Boolean = false
        private set

    @Volatile
    var currentVideoId: String? = null
        private set

    @Synchronized
    fun player(context: Context): ExoPlayer {
        exo?.let { return it }
        val app = context.applicationContext
        val renderers = DefaultRenderersFactory(app)
            // Bila decoder hardware gagal, coba decoder lain (software) otomatis.
            .setEnableDecoderFallback(true)
        // Buffer lebih besar dari default agar tahan jaringan naik-turun.
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(30_000, 90_000, 1_500, 3_000)
            .build()
        val player = ExoPlayer.Builder(app, renderers)
            .setLoadControl(loadControl)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(10_000)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.CONTENT_TYPE_MOVIE)
                    .build(),
                true
            )
            .build()
        exo = player
        return player
    }

    /**
     * Putar video dari daftar format. Mode audio-only hanya memakai track
     * audio (video tidak diunduh sama sekali). Mode video menggabungkan
     * track video+audio terpisah dengan MergingMediaSource. Live stream atau
     * video tanpa format adaptif diputar lewat manifest HLS.
     */
    fun playStreams(
        context: Context,
        streams: VideoStreams,
        startAudioOnly: Boolean,
        videoItag: Int? = null,
        startPositionMs: Long = 0L
    ) {
        val player = player(context)
        audioOnly = startAudioOnly
        currentVideoId = streams.videoId
        val ua = streams.userAgent.ifBlank { FALLBACK_UA }

        val hls = streams.hlsUrl
        val useHls = hls != null && (streams.isLive || streams.formats.isEmpty())

        val source: MediaSource = if (useHls && hls != null) {
            hlsSource(hls, ua)
        } else {
            val audio = streams.bestAudio()
            val video = if (startAudioOnly) null
            else (videoItag?.let { streams.videoByItag(it) } ?: streams.bestVideo())
            when {
                video != null && audio != null && !video.isMuxed() && video.itag != audio.itag ->
                    MergingMediaSource(progressive(video, ua), progressive(audio, ua))
                video != null && video.isMuxed() -> progressive(video, ua)
                else -> {
                    val only = audio ?: video
                    when {
                        only != null -> progressive(only, ua)
                        hls != null -> hlsSource(hls, ua)
                        else -> throw IllegalStateException(
                            "Tidak ada format stream yang bisa diputar"
                        )
                    }
                }
            }
        }

        // Mode musik pada HLS: matikan track video (tidak ada track audio terpisah).
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, startAudioOnly)
            .build()

        if (startPositionMs > 0) {
            player.setMediaSource(source, startPositionMs)
        } else {
            player.setMediaSource(source)
        }
        player.prepare()
        player.playWhenReady = true
        PlaybackService.start(context)
    }

    private fun httpFactory(ua: String): DefaultHttpDataSource.Factory =
        DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(20_000)
            .setUserAgent(ua)

    private fun hlsSource(url: String, ua: String): MediaSource =
        HlsMediaSource.Factory(httpFactory(ua))
            .createMediaSource(MediaItem.fromUri(url))

    /**
     * Source progresif dengan pembacaan per potongan (lihat
     * YoutubeChunkedDataSource): googlevideo membalas 403 untuk range
     * terbuka, tapi panjang file tetap dilaporkan penuh ke player.
     */
    private fun progressive(format: StreamFormat, ua: String): MediaSource {
        val http = httpFactory(ua)
        val factory = DataSource.Factory {
            YoutubeChunkedDataSource(http.createDataSource(), format.contentLength)
        }
        return ProgressiveMediaSource.Factory(factory)
            .createMediaSource(MediaItem.fromUri(format.url))
    }

    /** Putar file unduhan lokal. */
    fun playLocalFile(context: Context, file: File, videoId: String) {
        val player = player(context)
        audioOnly = file.extension.equals("m4a", ignoreCase = true) ||
            file.extension.equals("mp3", ignoreCase = true) ||
            file.extension.equals("opus", ignoreCase = true)
        currentVideoId = videoId
        val source = ProgressiveMediaSource.Factory(
            DefaultDataSource.Factory(context.applicationContext)
        ).createMediaSource(MediaItem.fromUri(Uri.fromFile(file)))
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, false)
            .build()
        player.setMediaSource(source)
        player.prepare()
        player.playWhenReady = true
        PlaybackService.start(context)
    }

    /** Putar konten dari Uri MediaStore (hasil unduhan). */
    fun playUri(context: Context, uri: Uri, videoId: String, audioOnlyFlag: Boolean) {
        val player = player(context)
        audioOnly = audioOnlyFlag
        currentVideoId = videoId
        val source = ProgressiveMediaSource.Factory(
            DefaultDataSource.Factory(context.applicationContext)
        ).createMediaSource(MediaItem.fromUri(uri))
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, false)
            .build()
        player.setMediaSource(source)
        player.prepare()
        player.playWhenReady = true
        PlaybackService.start(context)
    }

    @Synchronized
    fun releasePlayer() {
        exo?.release()
        exo = null
    }
}
