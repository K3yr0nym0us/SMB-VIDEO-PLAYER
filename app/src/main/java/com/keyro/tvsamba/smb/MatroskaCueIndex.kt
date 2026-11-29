@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.keyro.tvsamba.smb

import android.util.Log
import com.keyro.tvsamba.data.WatchCheckpoint
import kotlin.math.roundToLong

/**
 * Reads the Matroska Cues element directly from the SMB share.
 *
 * Media3 disables seeking for MKV files whose Cues are stored after the clusters (very common),
 * because the extractor cannot read them reliably over a remote source. Reading the index here
 * is cheap (a handful of small reads) and lets us build a seek map with exact cluster offsets.
 */
data class MatroskaIndex(
    val checkpoints: List<WatchCheckpoint>,
    val durationUs: Long,
)

// El parser EBML usa varios break por bucle de forma intencional para validar
// tamaños de elemento; separarlo en funciones dificultaría seguir el formato.
@Suppress("LoopWithTooManyJumpStatements")
class MatroskaCueIndex private constructor(
    private val fileLength: Long,
    private val readAt: (position: Long, length: Int) -> ByteArray,
) {
    private var segmentDataStart = 0L
    private var segmentDataEnd = fileLength
    private var timecodeScaleNs = DEFAULT_TIMECODE_SCALE_NS
    private var durationUs = 0L

    @Suppress("CyclomaticComplexMethod")
    fun build(): MatroskaIndex {
        if (fileLength <= 0L) return MatroskaIndex(emptyList(), 0L)

        val header = readAt(0, HEADER_PROBE_SIZE.toInt())
        var position = 0L
        while (position < header.size) {
            val element = parseHeader(header, position.toInt()) ?: break
            if (element.id == ID_SEGMENT) {
                segmentDataStart = element.dataPosition
                segmentDataEnd =
                    if (element.unknownSize) {
                        fileLength
                    } else {
                        minOf(fileLength, element.dataPosition + element.size)
                    }
                break
            }
            if (element.unknownSize) break
            position = element.dataPosition + element.size
        }
        if (segmentDataStart <= 0L) return MatroskaIndex(emptyList(), 0L)

        var cuesRelativePosition = -1L
        var position2 = segmentDataStart
        var visited = 0
        while (position2 < segmentDataEnd && visited < MAX_SEGMENT_ELEMENTS) {
            visited++
            val element = readElement(position2) ?: break
            when (element.id) {
                ID_SEEK_HEAD -> {
                    val data = readAt(element.dataPosition, element.size.coerceAtMost(MAX_HEADER_ELEMENT_SIZE).toInt())
                    val cues = parseSeekHead(data)
                    if (cues >= 0L) cuesRelativePosition = cues
                }
                ID_INFO -> {
                    val data = readAt(element.dataPosition, element.size.coerceAtMost(MAX_HEADER_ELEMENT_SIZE).toInt())
                    parseInfo(data)
                }
                ID_CLUSTER -> break
            }
            if (element.unknownSize) break
            position2 = element.dataPosition + element.size
        }

        var cuesPosition =
            if (cuesRelativePosition >= 0L) {
                segmentDataStart + cuesRelativePosition
            } else {
                -1L
            }
        if (cuesPosition < 0L || !looksLikeCues(cuesPosition)) {
            cuesPosition = findCuesInTail()
        }
        if (cuesPosition < 0L) return MatroskaIndex(emptyList(), durationUs)

        val cues = parseCues(cuesPosition) ?: return MatroskaIndex(emptyList(), durationUs)
        Log.d(TAG, "cue index: ${cues.size} points, duration=${durationUs}us")
        return MatroskaIndex(cues, durationUs)
    }

    private fun parseCues(cuesPosition: Long): List<WatchCheckpoint>? {
        val header = readElement(cuesPosition) ?: return null
        if (header.id != ID_CUES || header.unknownSize) return null
        if (header.size <= 0L || header.size > MAX_CUES_SIZE) return null

        val data = readAt(header.dataPosition, header.size.toInt())
        if (data.size < header.size) return null

        val checkpoints = ArrayList<WatchCheckpoint>(data.size / 20)
        var position = 0
        while (position < data.size) {
            val element = parseHeader(data, position) ?: break
            val end = element.dataPosition + element.size
            if (end > data.size) break
            if (element.id == ID_CUE_POINT) {
                parseCuePoint(data, element.dataPosition.toInt(), end.toInt())?.let(checkpoints::add)
            }
            position = end.toInt()
        }
        if (checkpoints.isEmpty()) return null
        return checkpoints
            .filter { it.bytePosition in 0 until fileLength }
            .sortedBy { it.timeUs }
            .distinctBy { it.bytePosition }
    }

    private fun parseCuePoint(
        data: ByteArray,
        start: Int,
        end: Int,
    ): WatchCheckpoint? {
        var timecode: Long? = null
        var clusterPosition: Long? = null
        var position = start
        while (position < end) {
            val element = parseHeader(data, position) ?: break
            val dataStart = element.dataPosition.toInt()
            val dataEnd = dataStart + element.size.toInt()
            if (dataEnd > end) break
            when (element.id) {
                ID_CUE_TIME -> timecode = readUnsigned(data, dataStart, element.size.toInt())
                ID_CUE_TRACK_POSITIONS -> {
                    var inner = dataStart
                    while (inner < dataEnd) {
                        val child = parseHeader(data, inner) ?: break
                        val childStart = child.dataPosition.toInt()
                        val childEnd = childStart + child.size.toInt()
                        if (childEnd > dataEnd) break
                        if (child.id == ID_CUE_CLUSTER_POSITION && clusterPosition == null) {
                            clusterPosition = readUnsigned(data, childStart, child.size.toInt())
                        }
                        inner = childEnd
                    }
                }
            }
            position = dataEnd
        }

        val time = timecode ?: return null
        val cluster = clusterPosition ?: return null
        val timeUs = (time.toDouble() * timecodeScaleNs / 1_000.0).roundToLong()
        return WatchCheckpoint(timeUs = timeUs, bytePosition = segmentDataStart + cluster)
    }

    private fun parseSeekHead(data: ByteArray): Long {
        var cuesPosition = -1L
        var position = 0
        while (position < data.size) {
            val element = parseHeader(data, position) ?: break
            val end = element.dataPosition.toInt() + element.size.toInt()
            if (end > data.size) break
            if (element.id == ID_SEEK) {
                var seekId = -1L
                var seekPosition = -1L
                var inner = element.dataPosition.toInt()
                while (inner < end) {
                    val child = parseHeader(data, inner) ?: break
                    val childStart = child.dataPosition.toInt()
                    val childEnd = childStart + child.size.toInt()
                    if (childEnd > end) break
                    when (child.id) {
                        ID_SEEK_ID -> seekId = readUnsigned(data, childStart, child.size.toInt())
                        ID_SEEK_POSITION -> seekPosition = readUnsigned(data, childStart, child.size.toInt())
                    }
                    inner = childEnd
                }
                if (seekId == ID_CUES && seekPosition >= 0L) cuesPosition = seekPosition
            }
            position = end
        }
        return cuesPosition
    }

    private fun parseInfo(data: ByteArray) {
        var position = 0
        while (position < data.size) {
            val element = parseHeader(data, position) ?: break
            val start = element.dataPosition.toInt()
            val end = start + element.size.toInt()
            if (end > data.size) break
            when (element.id) {
                ID_TIMECODE_SCALE -> {
                    val value = readUnsigned(data, start, element.size.toInt())
                    if (value > 0L) timecodeScaleNs = value
                }
                ID_DURATION -> {
                    val duration = readFloat(data, start, element.size.toInt())
                    if (duration > 0.0) {
                        durationUs = (duration * timecodeScaleNs / 1_000.0).roundToLong()
                    }
                }
            }
            position = end
        }
    }

    private fun looksLikeCues(position: Long): Boolean {
        val probe = readAt(position, 4)
        return probe.size == 4 &&
            probe[0] == 0x1C.toByte() &&
            probe[1] == 0x53.toByte() &&
            probe[2] == 0xBB.toByte() &&
            probe[3] == 0x6B.toByte()
    }

    private fun findCuesInTail(): Long {
        val size = minOf(fileLength, TAIL_SEARCH_SIZE).toInt()
        val start = fileLength - size
        val data = readAt(start, size)
        var index = data.size - 4
        while (index >= 0) {
            if (data[index] == 0x1C.toByte() &&
                data[index + 1] == 0x53.toByte() &&
                data[index + 2] == 0xBB.toByte() &&
                data[index + 3] == 0x6B.toByte()
            ) {
                val absolute = start + index
                if (looksLikeCues(absolute)) return absolute
            }
            index--
        }
        return -1L
    }

    private fun readElement(position: Long): Element? {
        if (position < 0L || position >= fileLength) return null
        val header = readAt(position, MAX_HEADER_SIZE)
        val element = parseHeader(header, 0) ?: return null
        return element.copy(dataPosition = position + element.dataPosition)
    }

    private fun parseHeader(
        data: ByteArray,
        offset: Int,
    ): Element? {
        val id = readId(data, offset) ?: return null
        val size = readVint(data, offset + id.second) ?: return null
        val headerSize = id.second + size.second
        val dataPosition = offset + headerSize
        return Element(
            id = id.first,
            size = size.first,
            dataPosition = dataPosition.toLong(),
            unknownSize = size.first == UNKNOWN_SIZE,
        )
    }

    private fun readId(
        data: ByteArray,
        offset: Int,
    ): Pair<Long, Int>? {
        if (offset < 0 || offset >= data.size) return null
        val length = vintLength(data[offset].toInt() and 0xFF)
        if (length == 0 || offset + length > data.size) return null
        var value = 0L
        for (index in 0 until length) {
            value = (value shl 8) or (data[offset + index].toLong() and 0xFF)
        }
        return value to length
    }

    private fun readVint(
        data: ByteArray,
        offset: Int,
    ): Pair<Long, Int>? {
        if (offset < 0 || offset >= data.size) return null
        val first = data[offset].toInt() and 0xFF
        val length = vintLength(first)
        if (length == 0 || offset + length > data.size) return null
        var value = (first and (0xFF shr length)).toLong()
        for (index in 1 until length) {
            value = (value shl 8) or (data[offset + index].toLong() and 0xFF)
        }
        val allOnes = (1L shl (7 * length)) - 1L
        return (if (value == allOnes) UNKNOWN_SIZE else value) to length
    }

    private fun vintLength(first: Int): Int {
        for (index in 0 until 8) {
            if (first and (0x80 shr index) != 0) return index + 1
        }
        return 0
    }

    private fun readUnsigned(
        data: ByteArray,
        offset: Int,
        size: Int,
    ): Long {
        if (size <= 0 || size > 8 || offset < 0 || offset + size > data.size) return 0L
        var value = 0L
        for (index in 0 until size) {
            value = (value shl 8) or (data[offset + index].toLong() and 0xFF)
        }
        return value
    }

    private fun readFloat(
        data: ByteArray,
        offset: Int,
        size: Int,
    ): Double {
        if (offset < 0 || offset + size > data.size) return 0.0
        return when (size) {
            4 -> {
                var bits = 0
                for (index in 0 until 4) {
                    bits = (bits shl 8) or (data[offset + index].toInt() and 0xFF)
                }
                java.lang.Float.intBitsToFloat(bits).toDouble()
            }
            8 -> {
                var bits = 0L
                for (index in 0 until 8) {
                    bits = (bits shl 8) or (data[offset + index].toLong() and 0xFF)
                }
                java.lang.Double.longBitsToDouble(bits)
            }
            else -> 0.0
        }
    }

    private data class Element(
        val id: Long,
        val size: Long,
        val dataPosition: Long,
        val unknownSize: Boolean,
    )

    companion object {
        private const val TAG = "MatroskaCueIndex"
        private const val DEFAULT_TIMECODE_SCALE_NS = 1_000_000L
        private const val UNKNOWN_SIZE = -1L
        private const val HEADER_PROBE_SIZE = 64L * 1024L
        private const val MAX_HEADER_SIZE = 16
        private const val MAX_HEADER_ELEMENT_SIZE = 1024L * 1024L
        private const val MAX_CUES_SIZE = 16L * 1024L * 1024L
        private const val TAIL_SEARCH_SIZE = 4L * 1024L * 1024L
        private const val MAX_SEGMENT_ELEMENTS = 64

        private const val ID_SEGMENT = 0x18538067L
        private const val ID_SEEK_HEAD = 0x114D9B74L
        private const val ID_SEEK = 0x4DBBL
        private const val ID_SEEK_ID = 0x53ABL
        private const val ID_SEEK_POSITION = 0x53ACL
        private const val ID_INFO = 0x1549A966L
        private const val ID_TIMECODE_SCALE = 0x2AD7B1L
        private const val ID_DURATION = 0x4489L
        private const val ID_CLUSTER = 0x1F43B675L
        private const val ID_CUES = 0x1C53BB6BL
        private const val ID_CUE_POINT = 0xBBL
        private const val ID_CUE_TIME = 0xB3L
        private const val ID_CUE_TRACK_POSITIONS = 0xB7L
        private const val ID_CUE_CLUSTER_POSITION = 0xF1L

        fun load(
            connection: SmbConnection,
            path: String,
        ): MatroskaIndex {
            val handle =
                runCatching { connection.open(path) }.getOrNull()
                    ?: return MatroskaIndex(emptyList(), 0L)
            return try {
                val length = connection.length(handle)
                MatroskaCueIndex(length) { position, count ->
                    val buffer = ByteArray(count)
                    var read = 0
                    while (read < count) {
                        val result = connection.read(handle, buffer, read, count - read, position + read)
                        if (result <= 0) break
                        read += result
                    }
                    if (read == count) buffer else buffer.copyOf(read)
                }.build()
            } catch (error: Exception) {
                Log.w(TAG, "No se pudo leer el índice de clústeres", error)
                MatroskaIndex(emptyList(), 0L)
            } finally {
                connection.close(handle)
            }
        }
    }
}
