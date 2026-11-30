package dev.silly.flight

import org.junit.Assert.*
import org.junit.Test

class DialogPaletteTest {
    @Test fun lightDarkAndLowContrastThemesStayReadable() {
        for (v in 0..255 step 5) {
            val palette = DialogPalette.from(listOf(v, v, v, 80), listOf(240, 240, 240, 255))
            assertEquals(255, palette.background ushr 24)
            assertTrue(DialogPalette.contrast(palette.background, palette.foreground) >= 4.5)
            assertTrue(DialogPalette.contrast(palette.background, palette.muted) >= 4.5)
            assertTrue(DialogPalette.contrast(palette.field, palette.foreground) >= 4.5)
        }
    }
    @Test fun validThemeHueIsRetainedAndInvalidColorsFallBack() {
        assertEquals(0xff27382a.toInt(), DialogPalette.from(listOf(39, 56, 42, 100)).background)
        val fallback = DialogPalette.from()
        for (invalid in listOf(null, listOf(1, 2), listOf(300, 2, 3, 255), listOf(1, 2, 3, 0))) {
            assertEquals(fallback, DialogPalette.from(invalid, invalid))
        }
    }
}
