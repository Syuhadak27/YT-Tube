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
 * Media3 sendiri mempromosikan service ke foreground (dengan notifikasi)
 * begitu pemutaran dimulai.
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

    /** Aplikasi di-swipe dari recents: lanjut hanya bila sedang memutar. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = session?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        session?.run {
            release()
        }
        session = null
        PlaybackEngine.releasePlayer()
        super.onDestroy()
    }

    companion object {
        /**
         * Jalankan service dari aplikasi yang sedang di foreground. Memakai
         * startService biasa: startForegroundService mewajibkan startForeground
         * dalam beberapa detik dan bisa membuat aplikasi crash bila pemutaran
         * gagal sebelum notifikasi muncul. Media3 yang memanggil
         * startForeground sendiri saat pemutaran benar-benar mulai.
         */
        fun start(context: Context) {
            val intent = Intent(context, PlaybackService::class.java)
            try {
                context.startService(intent)
            } catch (e: Exception) {
                runCatching { ContextCompat.startForegroundService(context, intent) }
            }
        }
    }
}
