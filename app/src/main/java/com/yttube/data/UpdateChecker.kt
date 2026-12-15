package com.yttube.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.yttube.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

/** Info rilis terbaru dari GitHub Releases repo YT Tube. */
data class UpdateInfo(
    val version: String,
    val apkUrl: String,
    val sizeBytes: Long,
    val pageUrl: String
)

/**
 * Pemeriksa update berdikari: membaca manifest `yttube.json` dari rilis
 * terbaru repo ini (URL yang sama dengan yang dihasilkan workflow CI),
 * memilih APK sesuai ABI perangkat, lalu mengunduh dan menyerahkannya ke
 * installer Android. Tidak ada server perantara dan tidak ada panggilan
 * GitHub API (tanpa batas rate unauthenticated).
 */
object UpdateChecker {

    private const val REPO = "Syuhadak27/YT-Tube"
    private const val MANIFEST_URL =
        "https://github.com/$REPO/releases/latest/download/yttube.json"

    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .build()

    suspend fun fetchLatest(): UpdateInfo? = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(MANIFEST_URL)
            .header("User-Agent", "YTTube-Android")
            .build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@use null
            val root = JSONObject(response.body?.string().orEmpty())
            val pkg = root.optJSONObject("package") ?: return@use null

            // Entri versi dengan versionCode tertinggi yang masih lebih baru.
            var bestVersion: String? = null
            var bestCode = BuildConfig.VERSION_CODE
            val names = root.keys()
            while (names.hasNext()) {
                val name = names.next()
                if (name == "package") continue
                val code = root.optJSONObject(name)?.optInt("versionCode") ?: continue
                if (code > bestCode) {
                    bestCode = code
                    bestVersion = name
                }
            }
            val version = bestVersion ?: return@use null

            fun urls(key: String): List<String> {
                val arr = pkg.optJSONArray(key) ?: return emptyList()
                return (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { u -> u.isNotBlank() } }
            }

            val abi = Build.SUPPORTED_ABIS.firstOrNull().orEmpty()
            val apkUrl = urls("downloadUrlList_$abi")
                .ifEmpty { urls("downloadUrlList") }
                .ifEmpty {
                    val keys = pkg.keys()
                    val all = mutableListOf<String>()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        if (k.startsWith("downloadUrlList_")) all += urls(k)
                    }
                    all
                }
                .firstOrNull() ?: return@use null

            val size = pkg.optLong("downloadSize_$abi")
                .takeIf { it > 0 } ?: pkg.optLong("downloadSize")

            UpdateInfo(
                version = version,
                apkUrl = apkUrl,
                sizeBytes = size,
                pageUrl = "https://github.com/$REPO/releases/tag/v$version"
            )
        }
    }

    suspend fun downloadApk(
        context: Context,
        info: UpdateInfo,
        onProgress: (Float) -> Unit
    ): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val out = File(dir, "YTTube-update.apk")
        if (out.exists()) out.delete()
        val request = Request.Builder().url(info.apkUrl).header("User-Agent", "YTTube-Android").build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IllegalStateException("HTTP ${response.code}")
            val body = response.body ?: throw IllegalStateException("Body kosong")
            val total = body.contentLength()
            var done = 0L
            body.byteStream().use { input ->
                out.outputStream().use { output ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buf)
                        if (read < 0) break
                        output.write(buf, 0, read)
                        done += read
                        if (total > 0) onProgress(done.toFloat() / total.toFloat())
                    }
                }
            }
        }
        out
    }

    fun install(context: Context, apk: File) {
        // Android 8+: izin "pasang aplikasi tidak dikenal" harus diberikan per aplikasi.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            val settings = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(settings)
            return
        }
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apk
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}
