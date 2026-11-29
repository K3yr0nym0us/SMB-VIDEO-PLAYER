package com.keyro.tvsamba.data

import android.content.Context
import org.json.JSONArray
import java.util.concurrent.Executors

data class WatchCheckpoint(
    val timeUs: Long,
    val bytePosition: Long,
)

data class WatchProgress(
    val path: String,
    val title: String,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAt: Long,
    val checkpoints: List<WatchCheckpoint> = emptyList(),
    val thumbnailPath: String? = null,
    val audioLanguage: String? = null,
    val subtitleLanguage: String? = null,
    val subtitlesEnabled: Boolean = true,
) {
    val fraction: Float
        get() = if (durationMs <= 0L) 0f else (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
}

class WatchStore(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(config: ConnectionConfig): List<WatchProgress> {
        val raw = prefs.getString(keyFor(config), null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (index in 0 until array.length()) {
                    val item = array.getJSONObject(index)
                    val checkpointArray = item.optJSONArray("checkpoints")
                    val checkpoints =
                        buildList {
                            if (checkpointArray != null) {
                                for (i in 0 until checkpointArray.length()) {
                                    val checkpoint = checkpointArray.getJSONObject(i)
                                    add(
                                        WatchCheckpoint(
                                            timeUs = checkpoint.getLong("time"),
                                            bytePosition = checkpoint.getLong("byte"),
                                        ),
                                    )
                                }
                            }
                        }
                    val progress =
                        WatchProgress(
                            path = item.getString("path"),
                            title = item.getString("title"),
                            positionMs = item.getLong("position"),
                            durationMs = item.getLong("duration"),
                            updatedAt = item.getLong("updated"),
                            checkpoints = checkpoints.sortedBy { it.timeUs }.takeLast(MAX_CHECKPOINTS),
                            thumbnailPath = item.optString("thumbnail", "").takeIf { it.isNotBlank() },
                            audioLanguage = item.optString("audioLang", "").takeIf { it.isNotBlank() },
                            subtitleLanguage = item.optString("subtitleLang", "").takeIf { it.isNotBlank() },
                            subtitlesEnabled = item.optBoolean("subtitlesEnabled", true),
                        )
                    if (progress.positionMs > 0L && progress.durationMs > 0L && progress.fraction < COMPLETED_FRACTION) {
                        add(progress)
                    }
                }
            }.sortedByDescending { it.updatedAt }
        }.getOrDefault(emptyList())
    }

    fun update(
        config: ConnectionConfig,
        progress: WatchProgress,
    ) {
        synchronized(storeLock) {
            val current = load(config).toMutableList()
            val previous = current.firstOrNull { it.path == progress.path }
            current.removeAll { it.path == progress.path }
            if (progress.positionMs > 0L && progress.durationMs > 0L && progress.fraction < COMPLETED_FRACTION) {
                current.add(progress)
            } else {
                previous?.thumbnailPath?.deleteFile()
            }
            current.sortByDescending { it.updatedAt }
            val kept = current.take(MAX_ITEMS)
            current.drop(MAX_ITEMS).forEach { it.thumbnailPath?.deleteFile() }
            save(config, kept)
        }
    }

    /**
     * Persiste el progreso fuera del hilo principal. Todas las escrituras del
     * reproductor pasan por el mismo ejecutor para conservar el orden.
     */
    fun updateAsync(
        config: ConnectionConfig,
        progress: WatchProgress,
    ) {
        writeExecutor.execute { runCatching { update(config, progress) } }
    }

    fun remove(
        config: ConnectionConfig,
        path: String,
    ) {
        synchronized(storeLock) {
            val current = load(config)
            current.filter { it.path == path }.forEach { it.thumbnailPath?.deleteFile() }
            save(config, current.filterNot { it.path == path })
        }
    }

    private fun String.deleteFile() {
        runCatching { java.io.File(this).delete() }
    }

    private fun save(
        config: ConnectionConfig,
        items: List<WatchProgress>,
    ) {
        val array = JSONArray()
        items.forEach { progress ->
            val checkpointArray = JSONArray()
            progress.checkpoints.takeLast(MAX_CHECKPOINTS).forEach { checkpoint ->
                checkpointArray.put(
                    org.json.JSONObject()
                        .put("time", checkpoint.timeUs)
                        .put("byte", checkpoint.bytePosition),
                )
            }
            array.put(
                org.json.JSONObject()
                    .put("path", progress.path)
                    .put("title", progress.title)
                    .put("position", progress.positionMs)
                    .put("duration", progress.durationMs)
                    .put("updated", progress.updatedAt)
                    .put("checkpoints", checkpointArray)
                    .put("thumbnail", progress.thumbnailPath.orEmpty())
                    .put("audioLang", progress.audioLanguage.orEmpty())
                    .put("subtitleLang", progress.subtitleLanguage.orEmpty())
                    .put("subtitlesEnabled", progress.subtitlesEnabled),
            )
        }
        prefs.edit().putString(keyFor(config), array.toString()).apply()
    }

    private fun keyFor(config: ConnectionConfig): String {
        return "watch_${Integer.toHexString(config.connectionKey.hashCode())}"
    }

    private companion object {
        // Compartido por todas las instancias de WatchStore para que la escritura
        // del reproductor y el borrado desde el navegador no se pisen.
        private val storeLock = Any()

        private val writeExecutor =
            Executors.newSingleThreadExecutor { runnable ->
                Thread(runnable, "watch-store-writer").apply { isDaemon = true }
            }

        const val PREFS_NAME = "tv_smb_watch"
        const val MAX_ITEMS = 24
        const val MAX_CHECKPOINTS = 4000
        const val COMPLETED_FRACTION = 0.9f
    }
}
