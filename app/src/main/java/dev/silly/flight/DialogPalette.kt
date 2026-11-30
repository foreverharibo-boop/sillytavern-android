package dev.silly.flight

import kotlin.math.pow
import kotlin.math.roundToInt

/** Solid native surfaces retain the theme's hue without transparent text or backdrop artifacts. */
data class DialogPalette(val background: Int, val foreground: Int, val muted: Int, val field: Int, val line: Int) {
    companion object {
        private fun rgb(r: Int, g: Int, b: Int) = (0xff shl 24) or (r shl 16) or (g shl 8) or b
        private fun channel(c: Int, shift: Int) = (c ushr shift) and 255
        fun mix(a: Int, b: Int, fraction: Double): Int {
            val c = intArrayOf(16, 8, 0).map { (channel(a, it) * (1 - fraction) + channel(b, it) * fraction).roundToInt() }
            return rgb(c[0], c[1], c[2])
        }
        private fun luminance(color: Int): Double {
            val c = intArrayOf(16, 8, 0).map { channel(color, it) / 255.0 }.map { if (it <= .04045) it / 12.92 else ((it + .055) / 1.055).pow(2.4) }
            return .2126 * c[0] + .7152 * c[1] + .0722 * c[2]
        }
        fun contrast(a: Int, b: Int): Double {
            val x = luminance(a); val y = luminance(b)
            return (maxOf(x, y) + .05) / (minOf(x, y) + .05)
        }
        private fun read(value: List<Int>?): Int? = value?.takeIf { it.size == 4 && it.all { n -> n in 0..255 } && it[3] > 0 }
            ?.let { rgb(it[0], it[1], it[2]) }
        fun from(background: List<Int>? = null, foreground: List<Int>? = null): DialogPalette {
            val bg = read(background) ?: rgb(248, 248, 246)
            val fallback = when {
                contrast(bg, rgb(32, 34, 36)) >= 4.5 -> rgb(32, 34, 36)
                contrast(bg, rgb(250, 250, 248)) >= 4.5 -> rgb(250, 250, 248)
                else -> rgb(0, 0, 0)
            }
            val fg = read(foreground)?.takeIf { contrast(bg, it) >= 4.5 } ?: fallback
            val muted = mix(bg, fg, .74).let { if (contrast(bg, it) >= 4.5) it else fg }
            val field = mix(bg, fg, .035).let { if (contrast(it, fg) >= 4.5) it else bg }
            return DialogPalette(bg, fg, muted, field, mix(bg, fg, .18))
        }
    }
}
