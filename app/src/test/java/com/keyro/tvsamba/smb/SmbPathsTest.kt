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
    fun videoExtensionsAreCaseInsensitive() {
        assertTrue(SmbPaths.isVideo("Pelicula.MKV"))
        assertTrue(SmbPaths.isVideo("video.mp4"))
        assertFalse(SmbPaths.isVideo("foto.jpg"))
        assertFalse(SmbPaths.isVideo("archivo.sin-extension"))
    }
}
