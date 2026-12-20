package com.novadesk.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class CoreLogicTest {

    @Before
    fun setUp() {
        DiagLog.clear()
    }

    @Test
    fun txNorm_normalizesTurkishAndPunctuation() {
        assertEquals("isigocu-wi-fi acik", Tx.norm("İşığöçü\u2013WI\u2011FI\u00A0AÇIK"))
        assertEquals("i", Tx.norm("I"))
        assertEquals("i", Tx.norm("ı"))
        assertEquals("", Tx.norm(null))
    }

    @Test
    fun tileSpec_respectsIncludeAndExcludeLists() {
        val wifi = TileSpec(
            key = "wifi",
            resNames = emptyList(),
            include = listOf("wi-fi", "wifi"),
            exclude = listOf("hotspot", "etkin nokta")
        )
        assertTrue(wifi.matches(Tx.norm("Wi-Fi, Açık")))
        assertFalse(wifi.matches(Tx.norm("Wi-Fi etkin noktası")))
        assertFalse(wifi.matches(Tx.norm("Bluetooth")))
    }

    @Test
    fun diagLog_respectsRingBufferLimitAndClear() {
        for (i in 1..180) {
            DiagLog.log("T", "msg-$i")
        }
        val lines = DiagLog.dump().lines()
        assertEquals(150, lines.size)
        assertTrue(lines.first().contains("msg-31"))
        assertTrue(lines.last().contains("msg-180"))

        DiagLog.clear()
        assertEquals("Kayıt yok.", DiagLog.dump())
    }

    @Test
    fun backendRegistry_resolvesByPriority() {
        val a11y = fakeBackend(BackendType.ACCESSIBILITY, true, "A11y ready")
        val shz = fakeBackend(BackendType.SHIZUKU, true, "Shizuku ready")
        val root = fakeBackend(BackendType.ROOT, false, "No root")

        val chosen = BackendRegistry.resolve(listOf(a11y, root, shz))
        assertNotNull(chosen)
        assertEquals(BackendType.SHIZUKU, chosen?.type)

        val snap = BackendRegistry.snapshot(listOf(root, shz, a11y))
        assertEquals(3, snap.size)
        assertFalse(snap[0].available)
        assertTrue(snap[1].available)

        assertNull(BackendRegistry.resolve(listOf(root)))
    }

    @Test
    fun zipSafety_blocksTraversalAndExcessiveRatio() {
        assertTrue(ZipSafety.isSafeEntryName("folder/file.txt"))
        assertFalse(ZipSafety.isSafeEntryName("../evil.sh"))
        assertFalse(ZipSafety.isSafeEntryName("folder/../../etc/passwd"))
        assertFalse(ZipSafety.isSafeEntryName("/abs/path.txt"))
        assertFalse(ZipSafety.isSafeEntryName("bad\u0000name.txt"))

        assertTrue(ZipSafety.isSafeRatio(1_000L, 10_000L))
        assertFalse(ZipSafety.isSafeRatio(1_000L, 500_000L))
    }

    private fun fakeBackend(type: BackendType, available: Boolean, detail: String): SystemBackend =
        object : SystemBackend {
            override val type: BackendType = type
            override fun isAvailable(): Boolean = available
            override fun describe(): String = detail
        }
}
