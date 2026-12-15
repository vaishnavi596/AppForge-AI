package ai.appforge.mobile.core

import android.app.Activity
import android.app.AlertDialog
import android.content.ContextWrapper
import ai.appforge.mobile.CoreApi
import ai.appforge.mobile.ShellInfo
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognizerIntent
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import ai.appforge.mobile.core.AppCore.Msg
import ai.appforge.mobile.core.AppCore.Companion.VERSION
import ai.appforge.mobile.core.AppCore.Companion.BG
import ai.appforge.mobile.core.AppCore.Companion.PANEL
import ai.appforge.mobile.core.AppCore.Companion.PANEL2
import ai.appforge.mobile.core.AppCore.Companion.GOLD
import ai.appforge.mobile.core.AppCore.Companion.TEXT
import ai.appforge.mobile.core.AppCore.Companion.MUTED
import ai.appforge.mobile.core.AppCore.Companion.GREEN
import ai.appforge.mobile.core.AppCore.Companion.RED

// 2.41.0: part of AppCore, moved into its own file so each file stays small enough for the app to read and change itself.

// ---------------- small UI kit (dark, compact) ----------------
internal fun AppCore.dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

internal fun AppCore.rounded(color: Int, stroke: Int? = null, r: Int = 10): GradientDrawable = GradientDrawable().apply {
    setColor(color)
    cornerRadius = dp(r).toFloat()
    if (stroke != null) setStroke(dp(1), stroke)
}

internal fun AppCore.label(value: String, size: Float = 14f, color: Int = TEXT, bold: Boolean = false): TextView =
    TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
        setPadding(0, dp(3), 0, dp(3))
        setTextIsSelectable(true)
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

/** 2.48.4: dialog body that can be selected (long-press / select all) — AlertDialog.setMessage text cannot. */
internal fun AppCore.textBox(value: String): android.widget.ScrollView = android.widget.ScrollView(this).apply {
    setPadding(dp(20), dp(8), dp(20), dp(4))
    addView(TextView(this@textBox).apply {
        text = value; textSize = 14f; setTextColor(TEXT); setTextIsSelectable(true)
    })
}

/** 2.48.4: info dialog with selectable text + "कॉपी सारा" + "ठीक". */
internal fun AppCore.showText(title: String, value: String, act: android.content.Context = this) {
    android.app.AlertDialog.Builder(act).setTitle(title).setView(textBox(value))
        .setPositiveButton("ठीक", null).setNeutralButton("📋 सारा कॉपी") { _, _ -> copyText(title, value) }.show()
}

internal fun AppCore.action(text: String, primary: Boolean = false, onClick: () -> Unit): Button =
    Button(this).apply {
        this.text = text
        isAllCaps = false
        textSize = 13f
        setTextColor(if (primary) BG else GOLD)
        background = rounded(if (primary) GOLD else PANEL, if (primary) null else GOLD)
        minHeight = dp(38)
        minimumHeight = dp(38)
        setPadding(dp(10), dp(4), dp(10), dp(4))
        val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        lp.setMargins(0, dp(3), dp(6), dp(3))
        layoutParams = lp
        setOnClickListener { onClick() }
    }

internal fun AppCore.field(hintText: String, lines: Int = 1): EditText = EditText(this).apply {
    hint = hintText
    setHintTextColor(MUTED)
    setTextColor(TEXT)
    textSize = 14f
    minLines = lines
    gravity = Gravity.TOP or Gravity.START
    background = rounded(PANEL, PANEL2)
    setPadding(dp(10), dp(8), dp(10), dp(8))
}

internal fun AppCore.row(vararg views: View): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL
    gravity = Gravity.CENTER_VERTICAL
    views.forEach { addView(it) }
}

internal fun AppCore.header(title: String, sub: String): LinearLayout {
    val bar = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(PANEL)
        setPadding(dp(14), dp(12), dp(14), dp(10))
    }
    val name = label("⚡ $title", 20f, GOLD, true)
    name.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
    bar.addView(row(name, label("v$VERSION", 12f, MUTED)))
    if (sub.isNotEmpty()) bar.addView(label(sub, 12f, MUTED))
    return bar
}

internal fun AppCore.base(title: String, sub: String, screen: String) {
    if (screen != "botking") stopBkTimer()
    prefs.edit().putString("screen", screen).apply()
    val root = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(BG)
    }
    root.addView(header(title, sub))
    content = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(12), dp(10), dp(12), dp(16))
    }
    val scroll = ScrollView(this)
    scroll.isFillViewport = true
    scroll.addView(content)
    scroll.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
    root.addView(scroll)
    fitInsets(root)
    setContentView(root)
}

internal fun AppCore.card(stroke: Int? = null): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    background = rounded(PANEL, stroke, 10)
    setPadding(dp(10), dp(8), dp(10), dp(8))
    val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
    lp.setMargins(0, dp(4), 0, dp(4))
    layoutParams = lp
}

internal fun AppCore.tile(icon: String, title: String, sub: String, onClick: () -> Unit): LinearLayout {
    val t = LinearLayout(this)
    t.orientation = LinearLayout.VERTICAL
    t.background = rounded(PANEL, PANEL2, 12)
    t.setPadding(dp(12), dp(12), dp(12), dp(12))
    val lp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
    lp.setMargins(dp(4), dp(4), dp(4), dp(4))
    t.layoutParams = lp
    t.addView(TextView(this).apply { text = icon; textSize = 24f })
    t.addView(TextView(this).apply { text = title; textSize = 15f; setTextColor(GOLD); setTypeface(typeface, Typeface.BOLD) })
    t.addView(TextView(this).apply { text = sub; textSize = 11f; setTextColor(MUTED) })
    t.isClickable = true
    t.setOnClickListener { onClick() }
    return t
}

internal fun AppCore.spacer(): View = View(this).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) }

// ---------------- home ----------------
/** 1.5.1: edge-to-edge (target 35) - keep the title below the status bar and the typing box above the keyboard. */
internal fun AppCore.fitInsets(root: View) {
    root.setOnApplyWindowInsetsListener { v, ins ->
        if (Build.VERSION.SDK_INT >= 30) {
            val b = ins.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime())
            v.setPadding(b.left, b.top, b.right, b.bottom)
        } else {
            @Suppress("DEPRECATION")
            v.setPadding(ins.systemWindowInsetLeft, ins.systemWindowInsetTop, ins.systemWindowInsetRight, ins.systemWindowInsetBottom)
        }
        ins
    }
    root.requestApplyInsets()
}

/** The real shell version (a const would be fixed into this code when it was built, not the installed shell's). */
internal fun AppCore.shellApi(): Int = try { ai.appforge.mobile.ShellInfo::class.java.getField("SHELL_API").getInt(null) } catch (t: Throwable) { 1 }

// ---------------- 2.44.0: compact pieces for the new home, chat and settings ----------------
/** a small rounded button (chip): 12sp, little padding, so many fit in a row. */
internal fun AppCore.chip(text: String, on: Boolean = false, onClick: () -> Unit): TextView = TextView(this).apply {
    this.text = text
    textSize = 12f
    setTextColor(if (on) BG else GOLD)
    background = rounded(if (on) GOLD else PANEL, GOLD, 14)
    setPadding(dp(10), dp(5), dp(10), dp(5))
    val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
    lp.setMargins(0, dp(2), dp(6), dp(2))
    layoutParams = lp
    isClickable = true
    setOnClickListener { onClick() }
}

/** a row of chips that scrolls sideways when it does not fit. */
internal fun AppCore.chipRow(vararg items: Pair<String, () -> Unit>): android.widget.HorizontalScrollView {
    val r = row()
    items.forEach { (t, f) -> r.addView(chip(t) { f() }) }
    return android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(r) }
}

/** a small button for a row of actions under an answer. */
internal fun AppCore.mini(text: String, onClick: () -> Unit): TextView = TextView(this).apply {
    this.text = text
    textSize = 11f
    setTextColor(GOLD)
    background = rounded(BG, PANEL2, 8)
    setPadding(dp(8), dp(4), dp(8), dp(4))
    val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
    lp.setMargins(0, dp(4), dp(5), 0)
    layoutParams = lp
    isClickable = true
    setOnClickListener { onClick() }
}

/** equal-width tabs; the chosen one is filled. */
internal fun AppCore.tabBar(names: List<Pair<String, String>>, current: String, onPick: (String) -> Unit): LinearLayout {
    val r = row()
    names.forEach { (key, title) ->
        val c = chip(title, key == current) { if (key != current) onPick(key) }
        c.gravity = Gravity.CENTER
        c.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(dp(2), dp(2), dp(2), dp(6)) }
        r.addView(c)
    }
    return r
}

/** a compact home tile: icon and name on one line, one small line under it. */
internal fun AppCore.tileS(icon: String, title: String, sub: String, onClick: () -> Unit): LinearLayout {
    val t = LinearLayout(this)
    t.orientation = LinearLayout.VERTICAL
    t.background = rounded(PANEL, PANEL2, 10)
    t.setPadding(dp(10), dp(8), dp(10), dp(8))
    t.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) }
    t.addView(TextView(this).apply { text = "$icon  $title"; textSize = 14f; setTextColor(GOLD); setTypeface(typeface, Typeface.BOLD) })
    t.addView(TextView(this).apply { text = sub; textSize = 11f; setTextColor(MUTED); maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
    t.isClickable = true
    t.setOnClickListener { onClick() }
    return t
}
