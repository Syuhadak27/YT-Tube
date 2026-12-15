package com.yttube.player

import android.content.Context
import android.net.Uri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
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

    // UA harus sama dengan konteks klien ANDROID yang dipakai InnertubeClient
    // saat meminta URL stream, agar server googlevideo konsisten.
    private const val ANDROID_UA =
        "com.google.android.youtube/20.02.37 (Linux; U; Android 15) gzip"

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
        val dataSource = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setUserAgent(ANDROID_UA)
        val player = ExoPlayer.Builder(app)
            .setMediaSourceFactory(DefaultMediaSourceFactory(app).setDataSourceFactory(dataSource))
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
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
     * track video+audio terpisah dengan MergingMediaSource.
     */
    fun playStreams(
        context: Context,
        streams: VideoStreams,
        startAudioOnly: Boolean,
        videoItag: Int? = null
    ) {
        val player = player(context)
        audioOnly = startAudioOnly
        currentVideoId = streams.videoId

        val audio = streams.bestAudio()
        val video = if (startAudioOnly) null
        else (videoItag?.let { streams.videoByItag(it) } ?: streams.bestVideo())

        val source = when {
            video != null && audio != null && video.itag != audio.itag ->
                MergingMediaSource(
                    boundedProgressive(context, video),
                    boundedProgressive(context, audio)
                )
            else -> {
                val only = audio ?: video
                    ?: throw IllegalStateException("Tidak ada format stream yang bisa diputar")
                boundedProgressive(context, only)
            }
        }
        player.setMediaSource(source)
        player.prepare()
        player.playWhenReady = true
        PlaybackService.start(context)
    }

    /**
     * Source progresif dengan range terbatas per format. Terbukti perlu:
     * googlevideo membalas 403 untuk request range terbuka (bytes=0-),
     * sedangkan range terbatas (bytes=0-4194303, dst.) dibalas 206.
     */
    private fun boundedProgressive(context: Context, format: StreamFormat): MediaSource {
        val httpFactory = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setUserAgent(ANDROID_UA)
        val boundedFactory = androidx.media3.datasource.DataSource.Factory {
            BoundedRangeDataSource(httpFactory.createDataSource(), format.contentLength)
        }
        return ProgressiveMediaSource.Factory(boundedFactory)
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
