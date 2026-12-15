package com.yttube

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import android.app.PictureInPictureParams
import android.util.Rational
import com.yttube.player.PlaybackEngine
import com.yttube.ui.YTubeApp
import com.yttube.ui.YTubeTheme

class MainActivity : ComponentActivity() {

    private var deepLinkVideoId by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        deepLinkVideoId = parseVideoId(intent)
        requestNotificationPermission()
        setContent {
            YTubeTheme {
                YTubeApp(
                    initialVideoId = deepLinkVideoId,
                    onDeepLinkHandled = { deepLinkVideoId = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        deepLinkVideoId = parseVideoId(intent)
    }

    /** Home/recents saat video (bukan mode musik) diputar → Picture-in-Picture. */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (PlaybackEngine.currentVideoId == null || PlaybackEngine.audioOnly) return
        val player = PlaybackEngine.player(this)
        if (player.playWhenReady && player.currentMediaItem != null) {
            enterPictureInPictureMode(
                PictureInPictureParams.Builder()
                    .setAspectRatio(Rational(16, 9))
                    .build()
            )
        }
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 41)
        }
    }

    private fun parseVideoId(intent: Intent?): String? {
        val data = intent?.data ?: return null
        return when (data.host) {
            "youtu.be" -> data.lastPathSegment
            "www.youtube.com", "m.youtube.com", "youtube.com" ->
                data.getQueryParameter("v")
            else -> null
        }?.takeIf { it.isNotBlank() }
    }
}
