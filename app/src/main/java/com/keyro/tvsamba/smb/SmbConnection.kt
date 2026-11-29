package com.keyro.tvsamba.smb

import android.util.Log
import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.msfscc.fileinformation.FileIdBothDirectoryInformation
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2CreateOptions
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.mssmb2.messages.SMB2Echo
import com.hierynomus.protocol.commons.EnumWithValue
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.connection.Connection
import com.hierynomus.smbj.session.Session
import com.hierynomus.smbj.share.DiskShare
import com.hierynomus.smbj.share.File
import com.keyro.tvsamba.data.ConnectionConfig
import com.rapid7.client.dcerpc.mssrvs.ServerService
import com.rapid7.client.dcerpc.transport.SMBTransportFactories
import java.io.IOException
import java.util.EnumSet
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

data class SmbEntry(
    val name: String,
    val isDirectory: Boolean,
    val isVideo: Boolean,
)

class SmbConnection {
    class FileHandle internal constructor(internal val file: File)

    private var client: SMBClient? = null
    private var connection: Connection? = null
    private var session: Session? = null
    private var share: DiskShare? = null

    @Volatile
    var currentConfig: ConnectionConfig? = null
        private set

    private val keepAliveExecutor =
        Executors.newSingleThreadScheduledExecutor { runnable ->
            Thread(runnable, "SmbKeepAlive").apply { isDaemon = true }
        }
    private val keepAliveRefs = AtomicInteger(0)

    @Volatile
    private var keepAliveFuture: ScheduledFuture<*>? = null

    fun acquireKeepAlive() {
        if (keepAliveRefs.incrementAndGet() == 1) {
            startKeepAlive()
        }
    }

    fun releaseKeepAlive() {
        val remaining = keepAliveRefs.decrementAndGet()
        if (remaining <= 0) {
            keepAliveRefs.set(0)
            stopKeepAlive()
        }
    }

    @Synchronized
    private fun startKeepAlive() {
        if (keepAliveFuture != null) return
        keepAliveFuture =
            keepAliveExecutor.scheduleWithFixedDelay(
                { pingKeepAlive() },
                KEEP_ALIVE_INTERVAL_SECONDS,
                KEEP_ALIVE_INTERVAL_SECONDS,
                TimeUnit.SECONDS,
            )
        Log.d(TAG, "SMB keep-alive started")
    }

    @Synchronized
    private fun stopKeepAlive() {
        keepAliveFuture?.cancel(false)
        keepAliveFuture = null
        Log.d(TAG, "SMB keep-alive stopped")
    }

    private fun pingKeepAlive() {
        val activeConnection = synchronized(this) { connection }
        if (activeConnection == null || !activeConnection.isConnected) return
        try {
            activeConnection.send<SMB2Echo>(SMB2Echo(activeConnection.negotiatedProtocol.dialect))
            Log.d(TAG, "SMB keep-alive echo sent")
        } catch (e: Exception) {
            Log.w(TAG, "SMB keep-alive failed", e)
        }
    }

    @Synchronized
    fun connect(config: ConnectionConfig) {
        val previousConfig = currentConfig
        close()
        val newClient =
            SMBClient(
                SmbConfig.builder()
                    .withTimeout(15, TimeUnit.SECONDS)
                    .withSoTimeout(20, TimeUnit.SECONDS)
                    .withReadBufferSize(1024 * 1024)
                    .withDirectoryLeasingEnabled(false)
                    .build(),
            )

        try {
            val newConnection = newClient.connect(config.host.trim(), config.port)
            val auth =
                AuthenticationContext(
                    config.username.trim(),
                    config.password.toCharArray(),
                    "",
                )
            val newSession = newConnection.authenticate(auth)
            val newShare =
                if (config.share.isBlank()) {
                    null
                } else {
                    newSession.connectShare(config.share.trim()) as DiskShare
                }

            client = newClient
            connection = newConnection
            session = newSession
            share = newShare
            currentConfig = config
        } catch (error: Throwable) {
            runCatching { newClient.close() }
            if (currentConfig == null) currentConfig = previousConfig
            throw error
        }
    }

    fun isConnectedTo(config: ConnectionConfig): Boolean {
        return currentConfig == config && connection?.isConnected == true &&
            (config.share.isBlank() || share?.isConnected == true)
    }

    @Synchronized
    fun listShares(): List<String> {
        val activeSession = session ?: throw IOException("No hay una sesión SMB activa")
        val transport = SMBTransportFactories.SRVSVC.getTransport(activeSession)
        val service = ServerService(transport)
        return service.getShares1()
            .asSequence()
            .filterNotNull()
            .filter { it.type == 0 && !it.netName.endsWith("$") }
            .map { it.netName }
            .distinct()
            .sortedWith(String.CASE_INSENSITIVE_ORDER)
            .toList()
    }

    @Synchronized
    fun selectShare(shareName: String): ConnectionConfig {
        val activeSession = session ?: throw IOException("No hay una sesión SMB activa")
        val activeConfig = currentConfig ?: throw IOException("No hay una conexión SMB activa")
        val selectedShare = activeSession.connectShare(shareName.trim()) as DiskShare
        share = selectedShare
        currentConfig = activeConfig.copy(share = shareName.trim())
        return requireNotNull(currentConfig)
    }

    @Synchronized
    fun list(path: String): List<SmbEntry> {
        val activeShare = share ?: throw IOException("No hay una conexión SMB activa")
        val normalizedPath = SmbPaths.normalize(path)
        return activeShare.list(normalizedPath)
            .asSequence()
            .filter { it.fileName != "." && it.fileName != ".." && !it.fileName.startsWith(".") }
            .filter {
                !EnumWithValue.EnumUtils.isSet(it.fileAttributes, FileAttributes.FILE_ATTRIBUTE_HIDDEN)
            }
            .map { info: FileIdBothDirectoryInformation ->
                val directory =
                    EnumWithValue.EnumUtils.isSet(
                        info.fileAttributes,
                        FileAttributes.FILE_ATTRIBUTE_DIRECTORY,
                    )
                SmbEntry(
                    name = info.fileName,
                    isDirectory = directory,
                    isVideo = !directory && SmbPaths.isPlayableVideo(info.fileName),
                )
            }
            .sortedWith(
                compareByDescending<SmbEntry> { it.isDirectory }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name },
            )
            .toList()
    }

    @Synchronized
    fun open(path: String): FileHandle {
        val config = currentConfig ?: throw IOException("No hay una conexión SMB activa")
        return try {
            openInternal(path)
        } catch (error: Exception) {
            connect(config)
            openInternal(path)
        }
    }

    private fun openInternal(path: String): FileHandle {
        val activeShare = share ?: throw IOException("No hay una conexión SMB activa")
        val file =
            activeShare.openFile(
                SmbPaths.normalize(path),
                EnumSet.of(AccessMask.FILE_READ_DATA),
                EnumSet.noneOf(FileAttributes::class.java),
                EnumSet.of(
                    SMB2ShareAccess.FILE_SHARE_READ,
                    SMB2ShareAccess.FILE_SHARE_WRITE,
                    SMB2ShareAccess.FILE_SHARE_DELETE,
                ),
                SMB2CreateDisposition.FILE_OPEN,
                EnumSet.of(SMB2CreateOptions.FILE_NON_DIRECTORY_FILE),
            )
        return FileHandle(file)
    }

    @Synchronized
    fun length(handle: FileHandle): Long = handle.file.length

    @Synchronized
    fun read(
        handle: FileHandle,
        buffer: ByteArray,
        bufferOffset: Int,
        length: Int,
        fileOffset: Long,
    ): Int {
        return handle.file.read(buffer, fileOffset, bufferOffset, length)
    }

    @Synchronized
    fun close(handle: FileHandle) {
        runCatching { handle.file.close() }
    }

    @Synchronized
    fun close() {
        runCatching { client?.close() }
        client = null
        connection = null
        session = null
        share = null
        currentConfig = null
    }

    companion object {
        private const val TAG = "SmbConnection"
        private const val KEEP_ALIVE_INTERVAL_SECONDS = 30L
        private val instance = SmbConnection()

        fun getInstance(): SmbConnection = instance
    }
}
