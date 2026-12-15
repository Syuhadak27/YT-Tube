package com.yttube.data

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaMuxer
import android.provider.MediaStore
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Pengunduh berdikari berbasis OkHttp + MediaMuxer bawaan Android.
 * Audio disimpan ke Music/YTube, video (digabung dari track terpisah) ke
 * Movies/YTube melalui MediaStore sehingga terbaca galeri/musik lain.
 */
object Downloader {

    private const val CHUNK = 4L * 1024L * 1024L

    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .build()

    suspend fun downloadAudio(
        context: Context,
        streams: VideoStreams,
        onProgress: (Float) -> Unit
    ): DownloadItem = withContext(Dispatchers.IO) {
        val format = streams.bestAudio()
            ?: throw IOException("Tidak ada format audio")
        val ext = when {
            format.mimeType.contains("mp4") -> "m4a"
            format.mimeType.contains("webm") -> "webm"
            else -> "bin"
        }
        val name = sanitize(streams.title) + "." + ext
        val tmp = File(File(context.cacheDir, "downloads").apply { mkdirs() }, streams.videoId + "." + ext)
        fetchToFile(format, streams.userAgent, tmp, onProgress)
        val uri = publish(context, tmp, name, format.mimeType.substringBefore(";"), true)
        DownloadItem(streams.videoId, streams.title, streams.author, name, "audio", uri)
    }

    suspend fun downloadVideo(
        context: Context,
        streams: VideoStreams,
        onProgress: (Float) -> Unit
    ): DownloadItem = withContext(Dispatchers.IO) {
        val video = streams.bestMp4Video() ?: throw IOException("Tidak ada format video MP4 (H.264)")
        val dir = File(context.cacheDir, "downloads").apply { mkdirs() }
        val name = sanitize(streams.title) + ".mp4"
        if (video.isMuxed()) {
            // Format gabungan (video+audio sekaligus): cukup unduh tanpa mux.
            val whole = File(dir, streams.videoId + ".merged.mp4")
            fetchToFile(video, streams.userAgent, whole) { onProgress(it * 0.95f) }
            val uri = publish(context, whole, name, "video/mp4", false)
            onProgress(1f)
            return@withContext DownloadItem(streams.videoId, streams.title, streams.author, name, "video", uri)
        }
        val audio = streams.bestAudio() ?: throw IOException("Tidak ada format audio")
        val vFile = File(dir, streams.videoId + ".video.mp4")
        val aFile = File(dir, streams.videoId + ".audio.m4a")
        fetchToFile(video, streams.userAgent, vFile) { onProgress(it * 0.6f) }
        fetchToFile(audio, streams.userAgent, aFile) { onProgress(0.6f + it * 0.3f) }
        val outFile = File(dir, streams.videoId + ".merged.mp4")
        mux(vFile, aFile, outFile)
        onProgress(0.95f)
        val uri = publish(context, outFile, name, "video/mp4", false)
        onProgress(1f)
        DownloadItem(streams.videoId, streams.title, streams.author, name, "video", uri)
    }

    /**
     * Unduh satu format ke file, per potongan 4 MiB dengan header Range
     * terbatas — googlevideo membalas 403 untuk GET tanpa range / range
     * terbuka. User-Agent harus sama dengan klien Innertube yang menghasilkan URL.
     */
    private fun fetchToFile(
        format: StreamFormat,
        userAgent: String,
        out: File,
        onProgress: (Float) -> Unit
    ) {
        val ua = userAgent.ifBlank { "com.google.android.youtube/20.10.38 (Linux; U; Android 11) gzip" }
        val total = format.contentLength
        if (out.exists()) out.delete()
        out.outputStream().use { output ->
            var done = 0L
            val buf = ByteArray(64 * 1024)
            while (true) {
                val end = if (total > 0) minOf(done + CHUNK, total) - 1 else done + CHUNK - 1
                val request = Request.Builder()
                    .url(format.url)
                    .header("User-Agent", ua)
                    .header("Range", "bytes=$done-$end")
                    .build()
                var got = 0L
                var reachedEof = false
                http.newCall(request).execute().use { response ->
                    if (response.code == 416 && total <= 0) {
                        reachedEof = true
                        return@use
                    }
                    if (response.code != 200 && response.code != 206) {
                        throw IOException("HTTP ${response.code}")
                    }
                    val body = response.body ?: throw IOException("Body kosong")
                    body.byteStream().use { input ->
                        while (true) {
                            val read = input.read(buf)
                            if (read < 0) break
                            output.write(buf, 0, read)
                            got += read
                            done += read
                            if (total > 0) onProgress((done.toFloat() / total.toFloat()).coerceAtMost(1f))
                        }
                    }
                    // Server mengabaikan Range dan mengirim seluruh file (200): selesai.
                    if (response.code == 200) reachedEof = true
                }
                if (reachedEof) break
                if (total > 0 && done >= total) break
                if (total <= 0 && got < CHUNK) break
                if (got == 0L) throw IOException("Unduhan berhenti pada byte $done")
            }
        }
        onProgress(1f)
    }

    /** Gabungkan track video+audio (mp4) dengan MediaExtractor/MediaMuxer. */
    private fun mux(videoFile: File, audioFile: File, outFile: File) {
        if (outFile.exists()) outFile.delete()
        // 0 = MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG4
        val muxer = MediaMuxer(outFile.absolutePath, 0)
        val extractors = mutableListOf<Pair<MediaExtractor, String>>()
        try {
            val trackMap = mutableMapOf<Pair<MediaExtractor, Int>, Int>()
            for ((file, kind) in listOf(videoFile to "video/", audioFile to "audio/")) {
                val extractor = MediaExtractor()
                extractor.setDataSource(file.absolutePath)
                extractors += extractor to kind
                for (i in 0 until extractor.trackCount) {
                    val format = extractor.getTrackFormat(i)
                    val mime = format.getString(android.media.MediaFormat.KEY_MIME).orEmpty()
                    if (mime.startsWith(kind)) {
                        extractor.selectTrack(i)
                        trackMap[extractor to i] = muxer.addTrack(format)
                    }
                }
            }
            muxer.start()
            val buffer = java.nio.ByteBuffer.allocate(1024 * 1024)
            val info = MediaCodec.BufferInfo()
            for ((extractor, _) in extractors) {
                while (true) {
                    val size = extractor.readSampleData(buffer, 0)
                    if (size < 0) break
                    val muxTrack = trackMap[extractor to extractor.sampleTrackIndex] ?: continue
                    info.offset = 0
                    info.size = size
                    info.presentationTimeUs = extractor.sampleTime
                    info.flags = extractor.sampleFlags
                    muxer.writeSampleData(muxTrack, buffer, info)
                    extractor.advance()
                }
            }
            muxer.stop()
        } finally {
            extractors.forEach { try { it.first.release() } catch (e: Exception) {} }
            try { muxer.release() } catch (e: Exception) {}
        }
    }

    private fun publish(
        context: Context,
        src: File,
        displayName: String,
        mimeType: String,
        isAudio: Boolean
    ): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val collection = if (isAudio) {
                MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            } else {
                MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            }
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(
                    MediaStore.MediaColumns.RELATIVE_PATH,
                    if (isAudio) "Music/YTube" else "Movies/YTube"
                )
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = context.contentResolver.insert(collection, values)
                ?: throw IOException("Gagal membuat entri MediaStore")
            context.contentResolver.openOutputStream(uri)?.use { out ->
                src.inputStream().use { it.copyTo(out) }
            } ?: throw IOException("Gagal membuka output MediaStore")
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            context.contentResolver.update(uri, values, null, null)
            return uri.toString()
        }
        // Android 8/9: folder khusus aplikasi (tetap bisa diputar dari Koleksi).
        val base = context.getExternalFilesDir(null) ?: context.filesDir
        val folder = File(base, if (isAudio) "Music/YTube" else "Movies/YTube").apply { mkdirs() }
        val dest = File(folder, displayName)
        src.copyTo(dest, overwrite = true)
        return android.net.Uri.fromFile(dest).toString()
    }

    private fun sanitize(title: String): String =
        title.replace(Regex("[^A-Za-z0-9 _-]"), "_").trim().take(60).ifBlank { "yttube" }
}
