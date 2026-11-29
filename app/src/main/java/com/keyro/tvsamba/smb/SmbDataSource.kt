@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.keyro.tvsamba.smb

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import java.io.IOException

class SmbDataSource(
    private val connection: SmbConnection,
    private val path: String,
    private val uri: Uri,
    private val onPosition: ((Long) -> Unit)? = null,
    private val onClusterPosition: ((Long) -> Unit)? = null,
) : DataSource {
    private var handle: SmbConnection.FileHandle? = null
    private var position = 0L
    private var bytesRemaining: Long = C.LENGTH_UNSET.toLong()
    private val readBuffer = ByteArray(MAX_READ_SIZE)
    private var bufferPosition = 0
    private var bufferLimit = 0

    override fun open(dataSpec: DataSpec): Long {
        handle?.let {
            connection.close(it)
            handle = null
        }
        val opened = connection.open(path)
        handle = opened

        val totalLength = connection.length(opened)
        val start = dataSpec.position
        if (start > totalLength) {
            connection.close(opened)
            handle = null
            throw DataSourceException(
                IOException("Posición SMB fuera de rango"),
                PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE,
            )
        }

        position = start
        bufferPosition = 0
        bufferLimit = 0
        val available = totalLength - start
        bytesRemaining =
            if (dataSpec.length == C.LENGTH_UNSET.toLong()) {
                available
            } else {
                minOf(dataSpec.length, available)
            }
        return bytesRemaining
    }

    override fun read(
        buffer: ByteArray,
        offset: Int,
        readLength: Int,
    ): Int {
        if (handle == null) throw IOException("El origen SMB no está abierto")
        if (readLength <= 0) return 0

        if (bufferPosition >= bufferLimit) {
            fillBuffer()
            if (bufferPosition >= bufferLimit) {
                return if (bytesRemaining == 0L) C.RESULT_END_OF_INPUT else 0
            }
        }

        val count = minOf(readLength, bufferLimit - bufferPosition)
        System.arraycopy(readBuffer, bufferPosition, buffer, offset, count)
        bufferPosition += count
        return count
    }

    private fun fillBuffer() {
        var lastError: Exception? = null
        repeat(3) { attempt ->
            try {
                val opened = handle ?: throw IOException("El origen SMB no está abierto")
                val requested = minOf(bytesRemaining.coerceAtLeast(0L), readBuffer.size.toLong()).toInt()
                if (requested <= 0) {
                    bufferPosition = 0
                    bufferLimit = 0
                    return
                }

                val readStart = position
                val read = connection.read(opened, readBuffer, 0, requested, position)
                if (read < 0) {
                    // smbj devuelve -1 cuando el servidor informa fin de archivo.
                    bytesRemaining = 0
                    bufferPosition = 0
                    bufferLimit = 0
                    return
                }
                if (read == 0) {
                    throw IOException("La lectura SMB no devolvió datos")
                }

                var index = 0
                while (index + 3 < read) {
                    if (readBuffer[index] == 0x1F.toByte() &&
                        readBuffer[index + 1] == 0x43.toByte() &&
                        readBuffer[index + 2] == 0xB6.toByte() &&
                        readBuffer[index + 3] == 0x75.toByte()
                    ) {
                        onClusterPosition?.invoke(readStart + index)
                        index += 4
                    } else {
                        index++
                    }
                }

                bufferPosition = 0
                bufferLimit = read
                position += read
                bytesRemaining -= read
                onPosition?.invoke(position)
                return
            } catch (error: Exception) {
                lastError = error
                if (attempt < 2) {
                    runCatching { handle?.let(connection::close) }
                    handle = runCatching { connection.open(path) }.getOrNull()
                    bufferPosition = 0
                    bufferLimit = 0
                    if (handle == null) {
                        Thread.sleep(200L * (attempt + 1))
                        handle = runCatching { connection.open(path) }.getOrNull()
                    }
                }
            }
        }
        throw IOException("Error leyendo SMB: ${lastError?.message}", lastError)
    }

    override fun addTransferListener(transferListener: TransferListener) = Unit

    override fun getUri(): Uri? = uri

    override fun getResponseHeaders(): Map<String, List<String>> = emptyMap()

    override fun close() {
        handle?.let(connection::close)
        handle = null
        bytesRemaining = C.LENGTH_UNSET.toLong()
        bufferPosition = 0
        bufferLimit = 0
    }

    private companion object {
        const val MAX_READ_SIZE = 512 * 1024
    }
}

class SmbDataSourceFactory(
    private val connection: SmbConnection,
    private val path: String,
    private val uri: Uri,
    private val onPosition: ((Long) -> Unit)? = null,
    private val onClusterPosition: ((Long) -> Unit)? = null,
) : DataSource.Factory {
    override fun createDataSource(): DataSource = SmbDataSource(connection, path, uri, onPosition, onClusterPosition)
}
