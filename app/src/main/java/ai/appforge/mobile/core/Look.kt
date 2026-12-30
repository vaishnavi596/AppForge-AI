package ai.appforge.mobile.core

import android.content.Context
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.StateListDrawable

/**
 * 2.75.0: the colours of the new home (look B) and of the GitHub strip: raised cards (soft shadow, gentle gradient, light top
 * edge) and buttons that press in. Two sets, dark (default, matches the rest of the app) and light; switch in the chat with
 * "होम रंग हल्का" / "होम रंग गहरा". Green and red are used only for passed and failed; cards get other hues.
 * Plain drawables only (no blur, no animation), so nothing is slow on the phone.
 */
object Look {
    // plain int colour math (android.graphics.Color's functions are stubs in the CI unit tests)
    private fun rgb(r: Int, g: Int, b: Int): Int = argb(255, r, g, b)
    private fun argb(a: Int, r: Int, g: Int, b: Int): Int = (a shl 24) or (r shl 16) or (g shl 8) or b
    private fun red(c: Int) = (c shr 16) and 0xFF
    private fun green(c: Int) = (c shr 8) and 0xFF
    private fun blue(c: Int) = c and 0xFF
    private val WHITE = -0x1
    private const val CLEAR = 0
    @Volatile var light = false

    // text
    val INK get() = if (light) rgb(24, 28, 38) else rgb(236, 239, 245)
    val INK2 get() = if (light) rgb(78, 86, 102) else rgb(170, 178, 194)
    val PAGE get() = if (light) rgb(238, 241, 247) else rgb(16, 19, 27)
    // state colours (passed / failed only), and the strip's blue
    val PASS get() = if (light) rgb(22, 128, 61) else rgb(74, 210, 120)
    val FAIL get() = if (light) rgb(196, 43, 43) else rgb(255, 104, 104)
    val AMBER get() = if (light) rgb(176, 112, 0) else rgb(255, 196, 84)
    val BLUE get() = if (light) rgb(37, 99, 214) else rgb(92, 152, 255)
    val BLUE_SOFT get() = if (light) rgb(150, 186, 245) else rgb(54, 88, 150)
    val GREY get() = if (light) rgb(214, 218, 226) else rgb(52, 58, 72)
    val BLUE_BG get() = if (light) rgb(226, 236, 255) else rgb(24, 38, 70)
    val GREEN_BG get() = if (light) rgb(224, 245, 231) else rgb(20, 50, 34)
    val RED_BG get() = if (light) rgb(253, 229, 229) else rgb(60, 24, 28)

    /** Card hues (not green/red): keys, CI, BOT KING, memory, settings, camera. */
    data class Hue(val bgLight: Int, val edgeLight: Int, val bgDark: Int, val edgeDark: Int) {
        val bg get() = if (light) bgLight else bgDark
        val edge get() = if (light) edgeLight else edgeDark
    }
    val AMBER_H = Hue(rgb(255, 240, 207), rgb(214, 148, 0), rgb(58, 44, 18), rgb(232, 170, 40))
    val TEAL_H = Hue(rgb(214, 244, 242), rgb(20, 138, 136), rgb(16, 52, 54), rgb(54, 196, 190))
    val VIOLET_H = Hue(rgb(236, 226, 255), rgb(118, 66, 214), rgb(40, 28, 70), rgb(160, 120, 255))
    val INDIGO_H = Hue(rgb(222, 230, 255), rgb(52, 82, 200), rgb(24, 32, 70), rgb(110, 140, 255))
    val SLATE_H = Hue(rgb(230, 233, 240), rgb(92, 102, 122), rgb(34, 38, 50), rgb(130, 140, 160))
    val CORAL_H = Hue(rgb(255, 232, 220), rgb(214, 96, 52), rgb(60, 32, 24), rgb(255, 140, 96))

    private fun shade(c: Int, f: Float): Int = rgb((red(c) * f).toInt().coerceIn(0, 255), (green(c) * f).toInt().coerceIn(0, 255), (blue(c) * f).toInt().coerceIn(0, 255))
    private fun mix(c: Int, d: Int, t: Float): Int = rgb((red(c) + (red(d) - red(c)) * t).toInt(), (green(c) + (green(d) - green(c)) * t).toInt(), (blue(c) + (blue(d) - blue(c)) * t).toInt())

    /** A raised card: a soft shadow below, a gentle top-to-bottom gradient, a light edge on top, a coloured rim. */
    fun raised(ctx: Context, bg: Int, edge: Int, radiusDp: Int = 14, pressed: Boolean = false): Drawable {
        val d = ctx.resources.displayMetrics.density
        val r = radiusDp * d
        val shadow = GradientDrawable().apply { cornerRadius = r; setColor(if (light) argb(60, 30, 40, 70) else argb(150, 0, 0, 0)) }
        val top = if (pressed) shade(bg, 0.94f) else mix(bg, WHITE, if (light) 0.55f else 0.10f)
        val bottom = if (pressed) mix(bg, WHITE, if (light) 0.2f else 0.05f) else shade(bg, if (light) 0.97f else 0.85f)
        val body = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(top, bottom)).apply { cornerRadius = r; setStroke((1.5f * d).toInt().coerceAtLeast(1), edge) }
        val shine = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(argb(if (light) 140 else 40, 255, 255, 255), CLEAR)).apply { cornerRadius = r }
        val off = (if (pressed) 1f else 3f) * d
        return LayerDrawable(arrayOf(shadow, body, shine)).apply {
            setLayerInset(0, 0, off.toInt(), 0, 0)              // shadow peeks out below
            setLayerInset(1, 0, 0, 0, off.toInt())              // body sits above it (moves down when pressed)
            setLayerInset(2, (2 * d).toInt(), (1 * d).toInt(), (2 * d).toInt(), (off + 14 * d).toInt())   // light top edge
        }
    }

    /** A button that presses in (the shadow shrinks and the face darkens while held). */
    fun pressable(ctx: Context, bg: Int, edge: Int, radiusDp: Int = 12): Drawable = StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_pressed), raised(ctx, bg, edge, radiusDp, true))
        addState(intArrayOf(), raised(ctx, bg, edge, radiusDp, false))
    }

    /** WCAG contrast of two colours (used by the tests: every text/background pair must be at least 4.5). */
    fun contrast(a: Int, b: Int): Double {
        fun lum(c: Int): Double { fun ch(v: Int): Double { val s = v / 255.0; return if (s <= 0.03928) s / 12.92 else Math.pow((s + 0.055) / 1.055, 2.4) }; return 0.2126 * ch(red(c)) + 0.7152 * ch(green(c)) + 0.0722 * ch(blue(c)) }
        val l1 = lum(a); val l2 = lum(b)
        return (maxOf(l1, l2) + 0.05) / (minOf(l1, l2) + 0.05)
    }
}
