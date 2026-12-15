package com.yttube.player

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

/**
 * Background playback service berbasis Media3 MediaSession.
 *
 * Service tidak membuat player sendiri — ia memasang player tunggal milik
 * PlaybackEngine ke MediaSession, sehingga notifikasi media/lockscreen/
 * kontrol headset mengendalikan pemutaran yang sama dengan layar video.
 * Dimulai sebagai foreground service (tipe mediaPlayback) saat tombol
 * play pertama ditekan dari aplikasi yang sedang di foreground.
 */
class PlaybackService : MediaSessionService() {

    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val player = PlaybackEngine.player(this)
        session = MediaSession.Builder(this, player).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? =
        session

    override fun onDestroy() {
        session?.run {
            player.release()
            release()
        }
        session = null
        PlaybackEngine.releasePlayer()
        super.onDestroy()
    }

    companion object {
        fun start(context: Context) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, PlaybackService::class.java)
            )
        }
    }
}
