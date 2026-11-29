package com.keyro.tvsamba.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectionConfigTest {
    @Test
    fun connectionKeyIgnoresCaseAndOuterSpaces() {
        val first = ConnectionConfig(host = " NAS.LOCAL ", port = 445, share = " Peliculas ", username = "", password = "a")
        val second = ConnectionConfig(host = "nas.local", port = 445, share = "peliculas", username = "user", password = "b")

        assertEquals(first.connectionKey, second.connectionKey)
    }

    @Test
    fun connectionKeyIncludesPortAndShare() {
        val config = ConnectionConfig(host = "nas", port = 1445, share = "Series", username = "", password = "")

        assertEquals("nas:1445/series", config.connectionKey)
    }

    @Test
    fun uncPathUsesWindowsNotation() {
        val config = ConnectionConfig(host = " 192.168.1.10 ", port = 445, share = " Multimedia ", username = "", password = "")

        assertEquals("\\\\192.168.1.10\\Multimedia", config.uncPath)
    }

    @Test
    fun toStringNeverLeaksThePassword() {
        val config = ConnectionConfig(host = "nas", port = 445, share = "share", username = "user", password = "super-secret")

        val text = config.toString()

        assertFalse(text.contains("super-secret"))
        assertTrue(text.contains("***"))
    }
}
