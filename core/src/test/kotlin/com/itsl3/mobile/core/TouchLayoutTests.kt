package com.itsl3.mobile.core

import com.itsl3.mobile.core.touch.TouchButton
import com.itsl3.mobile.core.touch.TouchLayoutCodec
import com.itsl3.mobile.core.touch.TouchPreset
import com.itsl3.mobile.core.touch.TouchPresets
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class TouchLayoutTests {
    @Test
    fun presetsAreDistinctAndCodecRoundTrip() {
        val ids = TouchPresets.all().map { it.id }.toSet()
        assertEquals(4, ids.size)
        for (p in TouchPresets.all()) {
            val encoded = TouchLayoutCodec.encode(p)
            val decoded = TouchLayoutCodec.decode(encoded)
            assertEquals(p.id, decoded.id)
            assertEquals(p.buttons.size, decoded.buttons.size)
        }
    }

    @Test
    fun normalizeClampsCoordinatesSizesAndIds() {
        val raw = TouchPreset(
            id = "custom", name = "很长".repeat(40),
            buttons = listOf(
                TouchButton(id = "bad id!!", label = "这是一个特别特别长的按键名称", x = -5f, y = 8f, wDp = 2, hDp = 999, alpha = 0.01f, kind = "weird"),
                TouchButton(id = "bad_id", label = "B", x = 0.5f, y = 0.5f),
            ),
        )
        val n = TouchLayoutCodec.normalize(raw)
        val b = n.buttons[0]
        assertTrue(b.id.all { it.isLetterOrDigit() || it == '_' || it == '-' })
        assertEquals(0.03f, b.x, 0.0001f)
        assertEquals(0.97f, b.y, 0.0001f)
        assertEquals(36, b.wDp)
        assertEquals(180, b.hDp)
        assertEquals(0.2f, b.alpha, 0.0001f)
        assertEquals("key", b.kind)
        assertEquals(2, n.buttons.map { it.id }.toSet().size)
    }

    @Test
    fun invalidJsonAndEmptyButtonsRejected() {
        assertThrows(IllegalArgumentException::class.java) { TouchLayoutCodec.decode("not json") }
        assertThrows(IllegalArgumentException::class.java) { TouchLayoutCodec.decode("{\"id\":\"x\",\"name\":\"x\",\"buttons\":[]}") }
        val f = File(System.getProperty("java.io.tmpdir"), "touch_test_${System.nanoTime()}.json")
        try {
            val p = TouchPresets.byId("pvp")
            TouchLayoutCodec.saveToFile(f, p)
            assertEquals(p.buttons.size, TouchLayoutCodec.loadFromFile(f, TouchPresets.minimal()).buttons.size)
        } finally { f.delete() }
    }
}
