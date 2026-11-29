@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.keyro.tvsamba.smb

import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.SeekPoint
import com.keyro.tvsamba.data.WatchCheckpoint

class SeekableMatroskaExtractor(
    private val delegate: Extractor,
    initialCheckpoints: List<WatchCheckpoint>,
    durationUsHint: Long,
    private val indexLoader: (() -> MatroskaIndex?)? = null,
) : Extractor by delegate {
    private val seekMap = DynamicSeekMap(initialCheckpoints, durationUsHint)

    @Volatile
    private var indexAttempted = false

    fun updateIndex(
        checkpoints: List<WatchCheckpoint>,
        durationUs: Long,
    ) {
        seekMap.update(checkpoints, durationUs)
    }

    override fun init(output: ExtractorOutput) {
        if (seekMap.isEmpty() && !indexAttempted && indexLoader != null) {
            indexAttempted = true
            indexLoader.invoke()?.let { index ->
                updateIndex(index.checkpoints, index.durationUs)
            }
        }
        delegate.init(
            object : ExtractorOutput by output {
                override fun seekMap(map: SeekMap) {
                    seekMap.setDelegateDuration(map.durationUs)
                    output.seekMap(seekMap)
                }
            },
        )
    }

    override fun getUnderlyingImplementation(): Extractor = delegate.getUnderlyingImplementation()

    private class DynamicSeekMap(
        checkpoints: List<WatchCheckpoint>,
        durationUsHint: Long,
    ) : SeekMap {
        @Volatile
        private var checkpoints: List<WatchCheckpoint> = checkpoints.sortedBy { it.timeUs }

        @Volatile
        private var delegateDurationUs: Long = 0L

        @Volatile
        private var indexDurationUs: Long = durationUsHint

        fun isEmpty(): Boolean = checkpoints.isEmpty()

        fun update(
            newCheckpoints: List<WatchCheckpoint>,
            durationUs: Long,
        ) {
            if (newCheckpoints.isNotEmpty()) checkpoints = newCheckpoints.sortedBy { it.timeUs }
            if (durationUs > 0L) indexDurationUs = durationUs
        }

        fun setDelegateDuration(durationUs: Long) {
            if (durationUs > 0L) delegateDurationUs = durationUs
        }

        override fun isSeekable(): Boolean = checkpoints.isNotEmpty()

        override fun getDurationUs(): Long {
            return when {
                indexDurationUs > 0L -> indexDurationUs
                delegateDurationUs > 0L -> delegateDurationUs
                else -> 0L
            }
        }

        override fun getSeekPoints(timeUs: Long): SeekMap.SeekPoints {
            val points = checkpoints
            if (points.isEmpty()) return SeekMap.SeekPoints(SeekPoint.START)
            val targetUs = timeUs.coerceAtLeast(0L)
            val checkpoint = points.lastOrNull { it.timeUs <= targetUs } ?: points.first()
            return SeekMap.SeekPoints(SeekPoint(checkpoint.timeUs, checkpoint.bytePosition))
        }
    }
}
