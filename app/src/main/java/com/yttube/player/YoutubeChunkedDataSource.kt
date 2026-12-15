package com.yttube.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import java.io.IOException

/**
 * DataSource untuk stream googlevideo yang membaca file per potongan terbatas.
 *
 * googlevideo membalas 403 untuk request range terbuka (`bytes=0-`), tetapi
 * menerima range dengan batas akhir (206). Class ini membuka potongan terbatas
 * (maks. [CHUNK] byte) satu per satu secara transparan, dan MELAPORKAN PANJANG
 * PENUH ke ExoPlayer — jadi seek dan pemutaran sampai akhir file tetap jalan
 * (versi sebelumnya melaporkan panjang 4 MB saja sehingga video terpotong).
 *
 * @param totalLength panjang total file (clen) bila diketahui, atau <= 0.
 */
class YoutubeChunkedDataSource(
    private val upstream: HttpDataSource,
    private val totalLength: Long
) : DataSource {

    private var baseSpec: DataSpec? = null
    private var openUri: Uri? = null
    private var position = 0L
    private var endExclusive = C.LENGTH_UNSET.toLong()
    private var chunkOpen = false
    private var chunkRequested = 0L
    private var chunkRead = 0L
    private var opened = false

    override fun addTransferListener(transferListener: TransferListener) {
        upstream.addTransferListener(transferListener)
    }

    @Throws(IOException::class)
    override fun open(dataSpec: DataSpec): Long {
        baseSpec = dataSpec
        openUri = dataSpec.uri
        position = dataSpec.position
        endExclusive = when {
            dataSpec.length != C.LENGTH_UNSET.toLong() -> dataSpec.position + dataSpec.length
            totalLength > 0 -> totalLength
            else -> C.LENGTH_UNSET.toLong()
        }
        if (endExclusive != C.LENGTH_UNSET.toLong() && position > endExclusive) {
            throw DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
        }
        opened = true
        openNextChunk()
        return if (endExclusive != C.LENGTH_UNSET.toLong()) {
            endExclusive - position
        } else {
            C.LENGTH_UNSET.toLong()
        }
    }

    @Throws(IOException::class)
    private fun openNextChunk() {
        val spec = baseSpec ?: throw IOException("DataSource belum dibuka")
        val length = if (endExclusive != C.LENGTH_UNSET.toLong()) {
            minOf(CHUNK, endExclusive - position)
        } else {
            CHUNK
        }
        upstream.open(spec.buildUpon().setPosition(position).setLength(length).build())
        chunkOpen = true
        chunkRequested = length
        chunkRead = 0L
    }

    private fun closeChunk() {
        if (chunkOpen) {
            try {
                upstream.close()
            } catch (e: IOException) {
                // diabaikan: kita sedang berpindah potongan / menutup.
            }
            chunkOpen = false
        }
    }

    @Throws(IOException::class)
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        while (true) {
            if (endExclusive != C.LENGTH_UNSET.toLong() && position >= endExclusive) {
                return C.RESULT_END_OF_INPUT
            }
            if (!chunkOpen) {
                try {
                    openNextChunk()
                } catch (e: HttpDataSource.InvalidResponseCodeException) {
                    // 416 saat panjang tidak diketahui = sudah lewat akhir file.
                    if (e.responseCode == 416 && endExclusive == C.LENGTH_UNSET.toLong()) {
                        return C.RESULT_END_OF_INPUT
                    }
                    throw e
                }
            }
            val n = upstream.read(buffer, offset, length)
            if (n == C.RESULT_END_OF_INPUT) {
                val shortChunk = chunkRead < chunkRequested
                closeChunk()
                // Panjang tidak diketahui dan potongan lebih pendek dari yang
                // diminta -> akhir file. Selain itu lanjut ke potongan berikut.
                if (endExclusive == C.LENGTH_UNSET.toLong() && shortChunk) {
                    return C.RESULT_END_OF_INPUT
                }
                if (endExclusive != C.LENGTH_UNSET.toLong() && shortChunk) {
                    // Server memotong lebih awal dari panjang yang dilaporkan.
                    throw IOException("Stream berakhir lebih awal pada byte $position")
                }
                continue
            }
            position += n
            chunkRead += n
            return n
        }
    }

    override fun getUri(): Uri? = openUri

    override fun getResponseHeaders(): Map<String, List<String>> =
        if (chunkOpen) upstream.responseHeaders else emptyMap()

    @Throws(IOException::class)
    override fun close() {
        try {
            closeChunk()
        } finally {
            opened = false
            baseSpec = null
        }
    }

    companion object {
        /** Ukuran potongan; 4 MiB terbukti dibalas 206 oleh googlevideo. */
        private const val CHUNK: Long = 4L * 1024L * 1024L
    }
}
