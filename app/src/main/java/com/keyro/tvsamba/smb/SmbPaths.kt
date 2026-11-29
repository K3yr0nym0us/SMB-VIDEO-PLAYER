package com.keyro.tvsamba.smb

object SmbPaths {
    private val multipleSeparators = Regex("\\\\+")

    // Solo los formatos que la app declara explícitamente al reproductor.
    private val playableVideoExtensions = setOf("mp4", "m4v", "mkv")

    fun normalize(path: String): String {
        if (path.isBlank()) return ""
        return path.trim()
            .replace('/', '\\')
            .trim('\\')
            .replace(multipleSeparators) { "\\" }
    }

    fun join(
        parent: String,
        child: String,
    ): String {
        val normalizedParent = normalize(parent)
        val normalizedChild = normalize(child)
        return if (normalizedParent.isEmpty()) normalizedChild else "$normalizedParent\\$normalizedChild"
    }

    fun parent(path: String): String {
        val normalized = normalize(path)
        val separator = normalized.lastIndexOf('\\')
        return if (separator < 0) "" else normalized.substring(0, separator)
    }

    fun displayName(
        path: String,
        share: String,
    ): String {
        val normalized = normalize(path)
        return if (normalized.isEmpty()) share else normalized.substringAfterLast('\\')
    }

    fun isPlayableVideo(name: String): Boolean {
        val extension = name.substringAfterLast('.', "").lowercase()
        return extension in playableVideoExtensions
    }
}
