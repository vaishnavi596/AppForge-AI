package ai.appforge.mobile.core

import android.content.Context
import android.graphics.Color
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
    @Volatile var light = false

    // text
    val INK get() = if (light) Color.rgb(24, 28, 38) else Color.rgb(236, 239, 245)
    val INK2 get() = if (light) Color.rgb(78, 86, 102) else Color.rgb(170, 178, 194)
    val PAGE get() = if (light) Color.rgb(238, 241, 247) else Color.rgb(16, 19, 27)
    // state colours (passed / failed only), and the strip's blue
    val PASS get() = if (light) Color.rgb(22, 128, 61) else Color.rgb(74, 210, 120)
    val FAIL get() = if (light) Color.rgb(196, 43, 43) else Color.rgb(255, 104, 104)
    val AMBER get() = if (light) Color.rgb(176, 112, 0) else Color.rgb(255, 196, 84)
    val BLUE get() = if (light) Color.rgb(37, 99, 214) else Color.rgb(92, 152, 255)
    val BLUE_SOFT get() = if (light) Color.rgb(150, 186, 245) else Color.rgb(54, 88, 150)
    val GREY get() = if (light) Color.rgb(214, 218, 226) else Color.rgb(52, 58, 72)
    val BLUE_BG get() = if (light) Color.rgb(226, 236, 255) else Color.rgb(24, 38, 70)
    val GREEN_BG get() = if (light) Color.rgb(224, 245, 231) else Color.rgb(20, 50, 34)
    val RED_BG get() = if (light) Color.rgb(253, 229, 229) else Color.rgb(60, 24, 28)

    /** Card hues (not green/red): keys, CI, BOT KING, memory, settings, camera. */
    data class Hue(val bgLight: Int, val edgeLight: Int, val bgDark: Int, val edgeDark: Int) {
        val bg get() = if (light) bgLight else bgDark
        val edge get() = if (light) edgeLight else edgeDark
    }
    val AMBER_H = Hue(Color.rgb(255, 240, 207), Color.rgb(214, 148, 0), Color.rgb(58, 44, 18), Color.rgb(232, 170, 40))
    val TEAL_H = Hue(Color.rgb(214, 244, 242), Color.rgb(20, 138, 136), Color.rgb(16, 52, 54), Color.rgb(54, 196, 190))
    val VIOLET_H = Hue(Color.rgb(236, 226, 255), Color.rgb(118, 66, 214), Color.rgb(40, 28, 70), Color.rgb(160, 120, 255))
    val INDIGO_H = Hue(Color.rgb(222, 230, 255), Color.rgb(52, 82, 200), Color.rgb(24, 32, 70), Color.rgb(110, 140, 255))
    val SLATE_H = Hue(Color.rgb(230, 233, 240), Color.rgb(92, 102, 122), Color.rgb(34, 38, 50), Color.rgb(130, 140, 160))
    val CORAL_H = Hue(Color.rgb(255, 232, 220), Color.rgb(214, 96, 52), Color.rgb(60, 32, 24), Color.rgb(255, 140, 96))

    private fun shade(c: Int, f: Float): Int = Color.rgb((Color.red(c) * f).toInt().coerceIn(0, 255), (Color.green(c) * f).toInt().coerceIn(0, 255), (Color.blue(c) * f).toInt().coerceIn(0, 255))
    private fun mix(c: Int, d: Int, t: Float): Int = Color.rgb((Color.red(c) + (Color.red(d) - Color.red(c)) * t).toInt(), (Color.green(c) + (Color.green(d) - Color.green(c)) * t).toInt(), (Color.blue(c) + (Color.blue(d) - Color.blue(c)) * t).toInt())

    /** A raised card: a soft shadow below, a gentle top-to-bottom gradient, a light edge on top, a coloured rim. */
    fun raised(ctx: Context, bg: Int, edge: Int, radiusDp: Int = 14, pressed: Boolean = false): Drawable {
        val d = ctx.resources.displayMetrics.density
        val r = radiusDp * d
        val shadow = GradientDrawable().apply { cornerRadius = r; setColor(if (light) Color.argb(60, 30, 40, 70) else Color.argb(150, 0, 0, 0)) }
        val top = if (pressed) shade(bg, 0.94f) else mix(bg, Color.WHITE, if (light) 0.55f else 0.10f)
        val bottom = if (pressed) mix(bg, Color.WHITE, if (light) 0.2f else 0.05f) else shade(bg, if (light) 0.97f else 0.85f)
        val body = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(top, bottom)).apply { cornerRadius = r; setStroke((1.5f * d).toInt().coerceAtLeast(1), edge) }
        val shine = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Color.argb(if (light) 140 else 40, 255, 255, 255), Color.TRANSPARENT)).apply { cornerRadius = r }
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
        fun lum(c: Int): Double { fun ch(v: Int): Double { val s = v / 255.0; return if (s <= 0.03928) s / 12.92 else Math.pow((s + 0.055) / 1.055, 2.4) }; return 0.2126 * ch(Color.red(c)) + 0.7152 * ch(Color.green(c)) + 0.0722 * ch(Color.blue(c)) }
        val l1 = lum(a); val l2 = lum(b)
        return (maxOf(l1, l2) + 0.05) / (minOf(l1, l2) + 0.05)
    }
}
