package com.keyro.tvsamba.smb

import com.keyro.tvsamba.data.ConnectionConfig

object SmbPaths {
    private val videoExtensions = setOf(
        "mp4", "m4v", "mkv", "webm", "mov", "ts", "m2ts", "mpg", "mpeg", "flv", "3gp"
    )

    fun normalize(path: String): String {
        if (path.isBlank()) return ""
        return path.trim()
            .replace('/', '\\')
            .trim('\\')
            .replace(Regex("\\\\+")) { "\\" }
    }

    fun join(parent: String, child: String): String {
        val normalizedParent = normalize(parent)
        val normalizedChild = normalize(child)
        return if (normalizedParent.isEmpty()) normalizedChild else "$normalizedParent\\$normalizedChild"
    }

    fun parent(path: String): String {
        val normalized = normalize(path)
        val separator = normalized.lastIndexOf('\\')
        return if (separator < 0) "" else normalized.substring(0, separator)
    }

    fun displayName(path: String, share: String): String {
        val normalized = normalize(path)
        return if (normalized.isEmpty()) share else normalized.substringAfterLast('\\')
    }

    fun fullPath(config: ConnectionConfig, path: String): String {
        val normalized = normalize(path)
        return if (normalized.isEmpty()) config.uncPath else "${config.uncPath}\\$normalized"
    }

    fun isVideo(name: String): Boolean {
        val extension = name.substringAfterLast('.', "").lowercase()
        return extension in videoExtensions
    }
}
