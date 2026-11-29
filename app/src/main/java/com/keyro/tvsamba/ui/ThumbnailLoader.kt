package com.keyro.tvsamba.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.widget.ImageView
import java.util.concurrent.Executors

/**
 * Decodifica y cachea las miniaturas de "Continuar viendo" fuera del hilo
 * principal. El tag de la vista evita aplicar una imagen antigua cuando el
 * ViewHolder se recicla mientras la decodificación está en curso.
 */
internal object ThumbnailLoader {
    private const val CACHE_BYTES = 8 * 1024 * 1024

    private val cache =
        object : LruCache<String, Bitmap>(CACHE_BYTES) {
            override fun sizeOf(
                key: String,
                value: Bitmap,
            ): Int = value.byteCount
        }

    private val executor =
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "thumbnail-loader").apply { isDaemon = true }
        }

    private val mainHandler = Handler(Looper.getMainLooper())

    fun load(
        path: String?,
        fallbackRes: Int,
        imageView: ImageView,
    ) {
        if (path.isNullOrBlank()) {
            imageView.tag = null
            imageView.setImageResource(fallbackRes)
            return
        }

        val cached = cache.get(path)
        if (cached != null) {
            imageView.tag = path
            imageView.setImageBitmap(cached)
            return
        }

        imageView.tag = path
        imageView.setImageResource(fallbackRes)
        executor.execute {
            val bitmap = decode(path)
            if (bitmap != null) cache.put(path, bitmap)
            mainHandler.post {
                if (imageView.tag != path) return@post
                if (bitmap != null) {
                    imageView.setImageBitmap(bitmap)
                } else {
                    imageView.setImageResource(fallbackRes)
                }
            }
        }
    }

    private fun decode(path: String): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val options = BitmapFactory.Options()
        return runCatching { BitmapFactory.decodeFile(path, options) }.getOrNull()
    }
}
