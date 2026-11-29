package com.keyro.tvsamba.smb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SmbPathsTest {
    @Test
    fun normalizeUsesBackslashesAndRemovesOuterSeparators() {
        assertEquals("Peliculas\\Series", SmbPaths.normalize("/Peliculas/Series/"))
        assertEquals("Peliculas\\Series", SmbPaths.normalize("\\\\Peliculas\\\\Series"))
        assertEquals("", SmbPaths.normalize("   "))
    }

    @Test
    fun joinAndParentRoundTrip() {
        val joined = SmbPaths.join("Peliculas\\Series", "Temporada 1")
        assertEquals("Peliculas\\Series\\Temporada 1", joined)
        assertEquals("Peliculas\\Series", SmbPaths.parent(joined))
        assertEquals("", SmbPaths.parent("Temporada 1"))
    }

    @Test
    fun onlyPlayableVideoExtensionsAreAccepted() {
        assertTrue(SmbPaths.isPlayableVideo("Pelicula.MKV"))
        assertTrue(SmbPaths.isPlayableVideo("video.mp4"))
        assertTrue(SmbPaths.isPlayableVideo("clip.M4V"))
        assertFalse(SmbPaths.isPlayableVideo("video.webm"))
        assertFalse(SmbPaths.isPlayableVideo("foto.jpg"))
        assertFalse(SmbPaths.isPlayableVideo("archivo.sin-extension"))
    }
}
