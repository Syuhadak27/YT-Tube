package com.yttube.player

import androidx.media3.common.C
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import java.io.IOException

/**
 * Pembungkus HttpDataSource yang selalu meminta range terbatas.
 *
 * Server googlevideo menolak request range terbuka (`bytes=0-`) dengan
 * HTTP 403, sedangkan range dengan batas akhir eksplisit diterima (206).
 * Player progresif ExoPlayer membuka stream tanpa panjang yang diketahui,
 * jadi setiap open() di sini diubah menjadi potongan terbatas
 * (maks. 4 MiB, atau sisa file bila diketahui) mengikuti contentLength
 * format stream yang bersangkutan.
 */
class BoundedRangeDataSource(
    private val delegate: HttpDataSource,
    private val totalLength: Long
) : HttpDataSource {

    override fun addTransferListener(listener: TransferListener) {
        delegate.addTransferListener(listener)
    }

    @Throws(IOException::class)
    override fun open(dataSpec: DataSpec): Long {
        val bounded = if (dataSpec.length == C.LENGTH_UNSET.toLong()) {
            val remaining = if (totalLength > 0) totalLength - dataSpec.position else CHUNK
            val length = if (remaining > 0) minOf(CHUNK, remaining) else CHUNK
            dataSpec.buildUpon().setLength(length).build()
        } else {
            dataSpec
        }
        return delegate.open(bounded)
    }

    @Throws(IOException::class)
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
        delegate.read(buffer, offset, length)

    override fun getUri() = delegate.uri

    override fun getResponseHeaders(): Map<String, List<String>> = delegate.responseHeaders

    @Throws(IOException::class)
    override fun close() {
        delegate.close()
    }

    override fun getResponseCode(): Int = delegate.responseCode

    override fun setRequestProperty(name: String, value: String) {
        delegate.setRequestProperty(name, value)
    }

    override fun clearRequestProperty(name: String) {
        delegate.clearRequestProperty(name)
    }

    override fun clearAllRequestProperties() {
        delegate.clearAllRequestProperties()
    }

    companion object {
        private const val CHUNK: Long = 4 * 1024 * 1024
    }
}
