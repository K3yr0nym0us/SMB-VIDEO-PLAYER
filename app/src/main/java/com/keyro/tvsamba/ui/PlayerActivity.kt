@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.keyro.tvsamba.ui

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import android.view.TextureView
import android.view.WindowManager
import androidx.appcompat.app.AppCompatActivity
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.mkv.MatroskaExtractor
import androidx.media3.ui.CaptionStyleCompat
import com.keyro.tvsamba.data.ConnectionConfig
import com.keyro.tvsamba.data.WatchCheckpoint
import com.keyro.tvsamba.data.WatchProgress
import com.keyro.tvsamba.data.SessionStore
import com.keyro.tvsamba.data.WatchStore
import com.keyro.tvsamba.databinding.ActivityPlayerBinding
import com.keyro.tvsamba.smb.MatroskaCueIndex
import com.keyro.tvsamba.smb.MatroskaIndex
import com.keyro.tvsamba.smb.SmbConnection
import com.keyro.tvsamba.smb.SeekableMatroskaExtractor
import com.keyro.tvsamba.smb.SmbDataSourceFactory
import java.io.File
import java.io.FileOutputStream

class PlayerActivity : AppCompatActivity() {
    private lateinit var binding: ActivityPlayerBinding
    private var player: ExoPlayer? = null
    private lateinit var path: String
    private lateinit var videoTitle: String
    private lateinit var watchStore: WatchStore
    private var watchConfig: ConnectionConfig? = null
    private var savedProgress: WatchProgress? = null
    private var resumePositionMs = 0L
    private var currentBytePosition = 0L
    private var currentClusterPosition = 0L
    private var cueCheckpoints: List<WatchCheckpoint> = emptyList()
    private var cueDurationUs: Long = 0L
    private var thumbnailCaptured = false
    private var playlistPaths: ArrayList<String> = arrayListOf()
    private var playlistTitles: ArrayList<String> = arrayListOf()
    private var playlistIndex: Int = -1
    private val progressSaveHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val progressSaveRunnable = object : Runnable {
        override fun run() {
            saveProgress()
            progressSaveHandler.postDelayed(this, 5_000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityPlayerBinding.inflate(layoutInflater)
        setContentView(binding.root)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val initialPath = intent.getStringExtra(EXTRA_PATH).orEmpty()
        val initialTitle = intent.getStringExtra(EXTRA_TITLE).orEmpty()
        playlistPaths = intent.getStringArrayListExtra(EXTRA_PLAYLIST_PATHS) ?: arrayListOf()
        playlistTitles = intent.getStringArrayListExtra(EXTRA_PLAYLIST_TITLES) ?: arrayListOf()
        playlistIndex = intent.getIntExtra(EXTRA_PLAYLIST_INDEX, -1)
        if (playlistPaths.isEmpty()) {
            playlistPaths = arrayListOf(initialPath)
            playlistTitles = arrayListOf(initialTitle)
            playlistIndex = 0
        } else if (playlistIndex < 0 || playlistIndex >= playlistPaths.size) {
            playlistIndex = playlistPaths.indexOf(initialPath).takeIf { it >= 0 } ?: 0
        }

        watchStore = WatchStore(this)
        watchConfig = SmbConnection.getInstance().currentConfig ?: SessionStore(this).load()
        loadCurrentItemState()
        binding.playerView.controllerAutoShow = false
        binding.playerView.hideController()
        binding.playerView.subtitleView?.setApplyEmbeddedStyles(true)
        binding.playerView.subtitleView?.setApplyEmbeddedFontSizes(true)
        binding.playerView.subtitleView?.setStyle(
            CaptionStyleCompat(
                Color.WHITE,
                Color.TRANSPARENT,
                Color.TRANSPARENT,
                CaptionStyleCompat.EDGE_TYPE_OUTLINE,
                Color.BLACK,
                Typeface.DEFAULT
            )
        )
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (binding.playerView.isControllerFullyVisible) {
                binding.playerView.hideController()
                return true
            }
            saveProgress()
            lastPlayerFinishedAt = System.currentTimeMillis()
            finish()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onStart() {
        super.onStart()
        SmbConnection.getInstance().acquireKeepAlive()
        initializePlayer()
    }

    override fun onResume() {
        super.onResume()
        player?.playWhenReady = true
    }

    override fun onPause() {
        player?.playWhenReady = false
        super.onPause()
    }

    override fun onStop() {
        saveProgress()
        releasePlayer()
        SmbConnection.getInstance().releaseKeepAlive()
        super.onStop()
    }

    private fun loadCurrentItemState() {
        path = playlistPaths.getOrElse(playlistIndex) { "" }
        videoTitle = playlistTitles.getOrElse(playlistIndex) { path.substringAfterLast('/') }
        savedProgress = watchConfig?.let { config ->
            watchStore.load(config).firstOrNull { it.path == path }
        }
        resumePositionMs = savedProgress?.positionMs ?: 0L
        thumbnailCaptured = savedProgress?.thumbnailPath?.let { File(it).exists() } == true
        currentBytePosition = 0L
        currentClusterPosition = 0L
        cueCheckpoints = emptyList()
        cueDurationUs = 0L
        binding.playerTitle.text = videoTitle
        binding.playerTitle.visibility = android.view.View.VISIBLE
        binding.playerTitle.removeCallbacks(hideTitleRunnable)
        binding.playerTitle.postDelayed(hideTitleRunnable, 4000)
    }

    private val hideTitleRunnable = Runnable {
        binding.playerTitle.visibility = android.view.View.GONE
    }

    private fun initializePlayer() {
        val config = watchConfig ?: SessionStore(this).load()
        if (player != null) return
        if (config == null || config.share.isBlank() || path.isBlank()) {
            finish()
            return
        }
        watchConfig = config

        binding.playerProgress.visibility = android.view.View.VISIBLE
        Thread {
            var connectionReady = false
            try {
                ensureMainConnection(config)
                connectionReady = true
                loadCueIndexIfNeeded()
            } catch (e: Exception) {
                android.util.Log.e("PlayerActivity", "No se pudo preparar la reproducción", e)
            }
            runOnUiThread {
                if (isFinishing || isDestroyed || player != null) return@runOnUiThread
                if (!connectionReady) {
                    binding.playerProgress.visibility = android.view.View.GONE
                    binding.playerError.visibility = android.view.View.VISIBLE
                    return@runOnUiThread
                }
                buildPlayer()
            }
        }.start()
    }

    private fun ensureMainConnection(config: ConnectionConfig) {
        val connection = SmbConnection.getInstance()
        if (!connection.isConnectedTo(config)) {
            connection.connect(config)
        }
    }

    private fun loadCueIndexIfNeeded() {
        val index = loadCueIndex(path) ?: return
        cueCheckpoints = index.checkpoints
        cueDurationUs = index.durationUs
    }

    /** Reads the Matroska Cues over a dedicated connection, or null if unavailable. */
    private fun loadCueIndex(targetPath: String): MatroskaIndex? {
        if (mimeTypeFor(targetPath) != MimeTypes.VIDEO_MATROSKA) return null
        val config = watchConfig ?: return null
        val indexConnection = SmbConnection()
        return try {
            indexConnection.connect(config)
            MatroskaCueIndex.load(indexConnection, targetPath)
        } catch (_: Exception) {
            null
        } finally {
            indexConnection.close()
        }
    }

    private fun buildPlayer() {
        val mediaSources = playlistPaths.mapIndexed { index, itemPath ->
            val itemUri = Uri.parse("smb://local/${itemPath.replace('\\', '/')}")
            val itemMimeType = mimeTypeFor(itemPath)
            val itemMediaItem = MediaItem.Builder()
                .setUri(itemUri)
                .setMediaId(itemPath)
                .apply { if (itemMimeType != null) setMimeType(itemMimeType) }
                .build()
            val dataSourceFactory = SmbDataSourceFactory(
                SmbConnection.getInstance(),
                itemPath,
                itemUri,
                { position -> if (playlistIndex == index) currentBytePosition = position },
                { position -> if (playlistIndex == index) currentClusterPosition = position }
            )
            val itemCheckpoints = if (index == playlistIndex) {
                mergeCheckpoints(savedProgress?.checkpoints.orEmpty(), cueCheckpoints)
            } else {
                emptyList()
            }
            val itemDurationUs = if (index == playlistIndex) {
                when {
                    cueDurationUs > 0L -> cueDurationUs
                    (savedProgress?.durationMs ?: 0L) > 0L -> (savedProgress?.durationMs ?: 0L) * 1_000L
                    else -> 0L
                }
            } else 0L
            val baseExtractorsFactory = DefaultExtractorsFactory()
                .setMatroskaExtractorFlags(MatroskaExtractor.FLAG_DISABLE_SEEK_FOR_CUES)
            val extractorsFactory = ExtractorsFactory {
                baseExtractorsFactory.createExtractors(itemUri, emptyMap()).map { extractor ->
                    if (itemMimeType == MimeTypes.VIDEO_MATROSKA &&
                        extractor.javaClass.name.contains("MatroskaExtractor")
                    ) {
                        // Episodes that are not open yet have no index in memory; read it
                        // lazily when the source is prepared so seeking keeps working there.
                        val indexLoader = if (itemCheckpoints.isEmpty()) {
                            { loadCueIndex(itemPath) }
                        } else {
                            null
                        }
                        SeekableMatroskaExtractor(
                            extractor,
                            itemCheckpoints,
                            itemDurationUs,
                            indexLoader
                        )
                    } else {
                        extractor
                    }
                }.toTypedArray()
            }
            ProgressiveMediaSource.Factory(dataSourceFactory, extractorsFactory)
                .createMediaSource(itemMediaItem)
        }

        val renderersFactory = DefaultRenderersFactory(this)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(30_000, 60_000, 3_000, 8_000)
            .build()
        val newPlayer = ExoPlayer.Builder(this)
            .setRenderersFactory(renderersFactory)
            .setLoadControl(loadControl)
            .build().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(C.USAGE_MEDIA)
                        .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                        .build(),
                    true
                )
                applyTrackPreferences(this)
                setMediaSources(mediaSources, playlistIndex, 0L)
                prepare()
                val initialCheckpoints = mergeCheckpoints(savedProgress?.checkpoints.orEmpty(), cueCheckpoints)
                val resumeTarget = resolveResumePosition(resumePositionMs, initialCheckpoints)
                if (resumeTarget > 0L) seekTo(playlistIndex, resumeTarget)
                addListener(object : Player.Listener {
                    override fun onPlaybackStateChanged(playbackState: Int) {
                        binding.playerProgress.visibility =
                            if (playbackState == Player.STATE_BUFFERING) android.view.View.VISIBLE else android.view.View.GONE
                        if (playbackState == Player.STATE_ENDED) {
                            saveCompletedProgress()
                            lastPlayerFinishedAt = System.currentTimeMillis()
                        }
                    }

                    override fun onPositionDiscontinuity(
                        oldPosition: Player.PositionInfo,
                        newPosition: Player.PositionInfo,
                        reason: Int
                    ) {
                        if (oldPosition.mediaItemIndex == newPosition.mediaItemIndex) return
                        val oldPath = oldPosition.mediaItem?.mediaId ?: return
                        if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION) {
                            saveProgressForPath(oldPath, oldPosition.positionMs, oldPosition.contentPositionMs, completed = true)
                        } else {
                            saveProgressForPath(oldPath, oldPosition.positionMs, oldPosition.contentPositionMs, completed = false)
                        }
                    }

                    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                        val newIndex = mediaItem?.mediaId?.let { id -> playlistPaths.indexOf(id) } ?: -1
                        if (newIndex < 0 || newIndex == playlistIndex) return
                        playlistIndex = newIndex
                        loadCurrentItemState()
                    }

                    override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
                        for (group in tracks.groups) {
                            if (group.type == C.TRACK_TYPE_TEXT) {
                                for (i in 0 until group.length) {
                                    val f = group.getTrackFormat(i)
                                    android.util.Log.d("PlayerActivity", "TEXT track[$i] mime=${f.sampleMimeType} lang=${f.language} label=${f.label} codecs=${f.codecs} selected=${group.isTrackSelected(i)} supported=${group.isTrackSupported(i)}")
                                }
                            }
                        }
                    }

                    override fun onCues(cues: androidx.media3.common.text.CueGroup) {
                        if (cues.cues.isNotEmpty()) {
                            android.util.Log.d("PlayerActivity", "CUES count=${cues.cues.size} first=${cues.cues[0].text}")
                        }
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        android.util.Log.e("PlayerActivity", "Player error", error)
                        binding.playerProgress.visibility = android.view.View.GONE
                        binding.playerError.visibility = android.view.View.VISIBLE
                    }
                })
            }

        player = newPlayer
        binding.playerView.player = newPlayer
        binding.playerView.setShowNextButton(playlistPaths.size > 1)
        binding.playerView.setShowPreviousButton(playlistPaths.size > 1)
        newPlayer.playWhenReady = true
        progressSaveHandler.removeCallbacks(progressSaveRunnable)
        progressSaveHandler.postDelayed(progressSaveRunnable, 5_000L)
    }

    private fun mergeCheckpoints(
        saved: List<WatchCheckpoint>,
        cue: List<WatchCheckpoint>
    ): List<WatchCheckpoint> {
        if (cue.isNotEmpty()) return cue
        return saved.sortedBy { it.timeUs }.distinctBy { it.bytePosition }
    }

    private fun resolveResumePosition(
        resumeMs: Long,
        checkpoints: List<WatchCheckpoint>
    ): Long {
        if (resumeMs <= 0L) return 0L
        if (checkpoints.isEmpty()) return resumeMs
        val resumeUs = resumeMs * 1_000L
        val checkpoint = checkpoints.lastOrNull { it.timeUs <= resumeUs } ?: return resumeMs
        return (checkpoint.timeUs / 1_000L).coerceAtLeast(0L)
    }

    private fun applyTrackPreferences(player: ExoPlayer) {
        val progress = savedProgress ?: return
        val builder = player.trackSelectionParameters.buildUpon()
        progress.audioLanguage?.let { builder.setPreferredAudioLanguage(it) }
        if (!progress.subtitlesEnabled) {
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
        } else {
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            progress.subtitleLanguage?.let { builder.setPreferredTextLanguage(it) }
        }
        player.trackSelectionParameters = builder.build()
    }

    private fun captureTrackPreferences(): Triple<String?, String?, Boolean> {
        val currentPlayer = player ?: return Triple(
            savedProgress?.audioLanguage,
            savedProgress?.subtitleLanguage,
            savedProgress?.subtitlesEnabled ?: true
        )
        var audioLanguage = savedProgress?.audioLanguage
        var subtitleLanguage = savedProgress?.subtitleLanguage
        var subtitlesEnabled = !currentPlayer.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)

        for (group in currentPlayer.currentTracks.groups) {
            if (!group.isSelected) continue
            when (group.type) {
                C.TRACK_TYPE_AUDIO -> {
                    val selectedIndex = (0 until group.length).firstOrNull { group.isTrackSelected(it) }
                    if (selectedIndex != null) {
                        audioLanguage = group.getTrackFormat(selectedIndex).language ?: audioLanguage
                    }
                }
                C.TRACK_TYPE_TEXT -> {
                    val selectedIndex = (0 until group.length).firstOrNull { group.isTrackSelected(it) }
                    if (selectedIndex != null) {
                        subtitlesEnabled = true
                        subtitleLanguage = group.getTrackFormat(selectedIndex).language ?: subtitleLanguage
                    }
                }
            }
        }

        if (currentPlayer.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)) {
            subtitlesEnabled = false
        }

        return Triple(audioLanguage, subtitleLanguage, subtitlesEnabled)
    }

    private fun mimeTypeFor(filePath: String): String? {
        return when (filePath.substringAfterLast('.', "").lowercase()) {
            "mkv" -> MimeTypes.VIDEO_MATROSKA
            "mp4", "m4v" -> MimeTypes.VIDEO_MP4
            else -> null
        }
    }

    private fun saveCompletedProgress() {
        val config = watchConfig ?: return
        val duration = savedProgress?.durationMs?.takeIf { it > 0L }
            ?: player?.duration?.takeIf { it > 0L } ?: return
        watchStore.update(
            config,
            WatchProgress(
                path = path,
                title = videoTitle,
                positionMs = duration,
                durationMs = duration,
                updatedAt = System.currentTimeMillis(),
                checkpoints = savedProgress?.checkpoints.orEmpty(),
                thumbnailPath = savedProgress?.thumbnailPath,
                audioLanguage = savedProgress?.audioLanguage,
                subtitleLanguage = savedProgress?.subtitleLanguage,
                subtitlesEnabled = savedProgress?.subtitlesEnabled ?: true
            )
        )
    }

    private fun saveProgressForPath(oldPath: String, positionMs: Long, contentPositionMs: Long, completed: Boolean) {
        val config = watchConfig ?: return
        val existing = watchStore.load(config).firstOrNull { it.path == oldPath }
        val isCurrent = oldPath == path
        val playerMatchesOld = player?.currentMediaItem?.mediaId == oldPath
        val fallbackDuration = positionMs.coerceAtLeast(contentPositionMs).coerceAtLeast(0L)
        val duration = when {
            playerMatchesOld && (player?.duration ?: 0L) > 0L -> player!!.duration
            isCurrent && (savedProgress?.durationMs ?: 0L) > 0L -> savedProgress!!.durationMs
            (existing?.durationMs ?: 0L) > 0L -> existing!!.durationMs
            completed && fallbackDuration > 0L -> fallbackDuration
            else -> 0L
        }
        if (duration <= 0L) return
        val pos = if (completed) duration else positionMs.coerceAtLeast(contentPositionMs).coerceAtLeast(0L)
        val title = when {
            isCurrent -> videoTitle
            existing != null -> existing.title
            else -> oldPath.substringAfterLast('/')
        }
        watchStore.update(
            config,
            WatchProgress(
                path = oldPath,
                title = title,
                positionMs = pos,
                durationMs = duration,
                updatedAt = System.currentTimeMillis(),
                checkpoints = if (isCurrent) savedProgress?.checkpoints.orEmpty() else existing?.checkpoints.orEmpty(),
                thumbnailPath = if (isCurrent) savedProgress?.thumbnailPath else existing?.thumbnailPath,
                audioLanguage = if (isCurrent) savedProgress?.audioLanguage else existing?.audioLanguage,
                subtitleLanguage = if (isCurrent) savedProgress?.subtitleLanguage else existing?.subtitleLanguage,
                subtitlesEnabled = if (isCurrent) (savedProgress?.subtitlesEnabled ?: true) else (existing?.subtitlesEnabled ?: true)
            )
        )
    }

    private fun saveProgress() {
        val currentPlayer = player ?: return
        val config = watchConfig ?: return
        if (currentPlayer.currentMediaItem?.mediaId != path) return
        val duration = currentPlayer.duration
        val position = currentPlayer.currentPosition
        if (duration <= 0L || position <= 0L) return

        val previous = savedProgress
        val checkpoints = if (cueCheckpoints.isNotEmpty()) {
            cueCheckpoints.toMutableList()
        } else {
            previous?.checkpoints.orEmpty().toMutableList()
        }
        if (cueCheckpoints.isEmpty()) {
            val lastCheckpoint = checkpoints.lastOrNull()
            val seekBytePosition = if (currentClusterPosition > 0L) currentClusterPosition else currentBytePosition
            if (seekBytePosition > 0L &&
                (lastCheckpoint == null || position - (lastCheckpoint.timeUs / 1_000L) >= CHECKPOINT_INTERVAL_MS)
            ) {
                checkpoints.add(WatchCheckpoint(position * 1_000L, seekBytePosition))
            }
        }

        val (audioLanguage, subtitleLanguage, subtitlesEnabled) = captureTrackPreferences()
        val thumbnailPath = captureThumbnail() ?: previous?.thumbnailPath
        if (thumbnailPath != null) thumbnailCaptured = true
        watchStore.update(
            config,
            WatchProgress(
                path = path,
                title = videoTitle,
                positionMs = position,
                durationMs = duration,
                updatedAt = System.currentTimeMillis(),
                checkpoints = checkpoints,
                thumbnailPath = thumbnailPath,
                audioLanguage = audioLanguage,
                subtitleLanguage = subtitleLanguage,
                subtitlesEnabled = subtitlesEnabled
            )
        )
        savedProgress = watchStore.load(config).firstOrNull { it.path == path }
        resumePositionMs = position
    }

    private fun captureThumbnail(): String? {
        val textureView = binding.playerView.videoSurfaceView as? TextureView ?: return null
        if (!textureView.isAvailable) return null
        val source = runCatching { textureView.bitmap }.getOrNull() ?: return null
        val bitmap = runCatching {
            val scaled = Bitmap.createScaledBitmap(source, 320, 180, true)
            if (scaled !== source) source.recycle()
            scaled
        }.getOrElse {
            source.recycle()
            return null
        }

        val file = File(filesDir, "watch_thumb_${Math.abs(path.hashCode())}.jpg")
        return try {
            FileOutputStream(file).use { stream ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 85, stream)
            }
            file.absolutePath
        } catch (_: Exception) {
            null
        } finally {
            runCatching { bitmap.recycle() }
        }
    }

    private fun releasePlayer() {
        progressSaveHandler.removeCallbacks(progressSaveRunnable)
        val oldPlayer = player ?: return
        binding.playerView.player = null
        oldPlayer.release()
        player = null
    }

    override fun onDestroy() {
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        super.onDestroy()
    }

    companion object {
        const val EXTRA_PATH = "extra_path"
        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_PLAYLIST_PATHS = "extra_playlist_paths"
        const val EXTRA_PLAYLIST_TITLES = "extra_playlist_titles"
        const val EXTRA_PLAYLIST_INDEX = "extra_playlist_index"
        const val CHECKPOINT_INTERVAL_MS = 5_000L
        var lastPlayerFinishedAt = 0L
    }
}
