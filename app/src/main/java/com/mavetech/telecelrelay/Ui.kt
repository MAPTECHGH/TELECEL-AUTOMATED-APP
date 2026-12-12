package com.mavetech.telecelrelay

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.color.MaterialColors

/** Spacing scale used everywhere: 4 · 8 · 12 · 16 · 24 dp. */
object Space {
    const val XS = 4
    const val S = 8
    const val M = 12
    const val L = 16
    const val XL = 24
}

const val WEBSITE = "https://www.mavetechservices.com"
const val WHATSAPP = "https://wa.me/maptechgh"
const val DEVELOPER = "M-AVETECH IT SERVICES"

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

fun Context.attrColor(attr: Int): Int = MaterialColors.getColor(this, attr, Color.BLACK)

fun Context.toneColor(t: Tone): Int = getColor(
    when (t) {
        Tone.GOOD -> R.color.tone_good
        Tone.WARN -> R.color.tone_warn
        Tone.BAD -> R.color.tone_bad
        Tone.INFO -> R.color.tone_info
        Tone.MUTED -> R.color.tone_muted
    },
)

fun Context.column(padding: Int = 0, spacing: Int = 0): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    if (padding > 0) setPadding(dp(padding), dp(padding), dp(padding), dp(padding))
    if (spacing > 0) {
        showDividers = LinearLayout.SHOW_DIVIDER_MIDDLE
        dividerDrawable = GradientDrawable().apply { setSize(1, dp(spacing)); setColor(Color.TRANSPARENT) }
    }
}

fun Context.row(spacing: Int = Space.S): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL
    gravity = Gravity.CENTER_VERTICAL
    showDividers = LinearLayout.SHOW_DIVIDER_MIDDLE
    dividerDrawable = GradientDrawable().apply { setSize(dp(spacing), 1); setColor(Color.TRANSPARENT) }
}

private fun Context.text(s: CharSequence, sp: Float, color: Int, bold: Boolean): TextView = TextView(this).apply {
    text = s
    textSize = sp
    setTextColor(color)
    if (bold) setTypeface(typeface, Typeface.BOLD)
    setLineSpacing(0f, 1.15f)
}

fun Context.heading(s: CharSequence, sp: Float = 20f) = text(s, sp, attrColor(com.google.android.material.R.attr.colorOnSurface), true).apply {
    ViewCompat.setAccessibilityHeading(this, true)
}

fun Context.title(s: CharSequence) = text(s, 16f, attrColor(com.google.android.material.R.attr.colorOnSurface), true)
fun Context.body(s: CharSequence) = text(s, 15f, attrColor(com.google.android.material.R.attr.colorOnSurface), false)
fun Context.muted(s: CharSequence, sp: Float = 13.5f) = text(s, sp, attrColor(com.google.android.material.R.attr.colorOnSurfaceVariant), false)

/** A status pill: symbol + words, never colour alone. */
fun Context.pill(look: StatusLook): TextView = TextView(this).apply {
    val c = toneColor(look.tone)
    text = getString(R.string.pill, look.symbol, look.label)
    textSize = 12.5f
    setTypeface(typeface, Typeface.BOLD)
    setTextColor(c)
    setPadding(dp(10), dp(4), dp(10), dp(4))
    background = GradientDrawable().apply {
        cornerRadius = dp(999).toFloat()
        setColor(Color.argb(38, Color.red(c), Color.green(c), Color.blue(c)))
    }
    contentDescription = "Status: ${look.label}"
}

fun Context.card(padding: Int = Space.L, spacing: Int = Space.S, block: LinearLayout.() -> Unit): MaterialCardView {
    val inner = column(padding, spacing)
    inner.block()
    return MaterialCardView(this).apply {
        radius = dp(18).toFloat()
        cardElevation = 0f
        strokeWidth = dp(1)
        strokeColor = attrColor(com.google.android.material.R.attr.colorOutlineVariant)
        setCardBackgroundColor(attrColor(com.google.android.material.R.attr.colorSurfaceContainerLow))
        addView(inner)
    }
}

fun Context.button(label: String, style: String = "filled", onClick: (View) -> Unit): MaterialButton {
    val attr = when (style) {
        "outlined" -> com.google.android.material.R.attr.materialButtonOutlinedStyle
        "text" -> com.google.android.material.R.attr.borderlessButtonStyle
        "tonal" -> com.google.android.material.R.attr.materialButtonStyle
        else -> com.google.android.material.R.attr.materialButtonStyle
    }
    return MaterialButton(this, null, attr).apply {
        text = label
        isAllCaps = false
        minHeight = dp(48)
        if (style == "tonal") {
            backgroundTintList = ColorStateList.valueOf(attrColor(com.google.android.material.R.attr.colorSecondaryContainer))
            setTextColor(attrColor(com.google.android.material.R.attr.colorOnSecondaryContainer))
        }
        setOnClickListener(onClick)
    }
}

fun View.full(height: Int = ViewGroup.LayoutParams.WRAP_CONTENT): View {
    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height)
    return this
}

fun View.weight(w: Float = 1f): View {
    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, w)
    return this
}

fun Context.logo(sizeDp: Int): ImageView = ImageView(this).apply {
    setImageResource(R.drawable.brand_logo)
    adjustViewBounds = true
    scaleType = ImageView.ScaleType.FIT_CENTER
    contentDescription = getString(R.string.logo_desc)
    layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
}

/** Loading, empty and error states share one box. */
fun Context.stateBox(message: String, loading: Boolean = false, action: String? = null, onAction: (() -> Unit)? = null): View {
    val box = column(Space.XL, Space.M).apply { gravity = Gravity.CENTER_HORIZONTAL }
    if (loading) box.addView(ProgressBar(this).apply { isIndeterminate = true; contentDescription = getString(R.string.loading) })
    box.addView(muted(message, 15f).apply { gravity = Gravity.CENTER })
    if (action != null && onAction != null) box.addView(button(action, "outlined") { onAction() })
    return box
}

fun Context.openLink(url: String) {
    try {
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(this, getString(R.string.no_app_for_link), Toast.LENGTH_LONG).show()
    }
}

/** "Developed by M-AVETECH IT SERVICES" with WhatsApp and website buttons (Home card, About and first-run popup). */
fun Context.developerBlock(): LinearLayout = column(0, Space.S).apply {
    addView(muted(getString(R.string.developed_by_label)))
    addView(title(DEVELOPER))
    val r = row()
    r.addView(button(getString(R.string.whatsapp_us), "filled") { openLink(WHATSAPP) }.weight())
    r.addView(button(getString(R.string.website), "outlined") { openLink(WEBSITE) }.weight())
    addView(r.full())
}

fun AppCompatActivity.showDeveloper() {
    AlertDialog.Builder(this)
        .setTitle(R.string.app_name)
        .setView(FrameLayout(this).apply {
            setPadding(dp(Space.XL), dp(Space.S), dp(Space.XL), 0)
            addView(developerBlock())
        })
        .setPositiveButton(R.string.close, null)
        .show()
}

/** Pads a view for the status bar / navigation bar / cut-outs / keyboard (the app draws edge to edge). */
fun View.insets(top: Boolean, bottom: Boolean, ime: Boolean = false) {
    val l = paddingLeft
    val t = paddingTop
    val r = paddingRight
    val b = paddingBottom
    ViewCompat.setOnApplyWindowInsetsListener(this) { v, w ->
        val bars = w.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
        val kb = if (ime) w.getInsets(WindowInsetsCompat.Type.ime()).bottom else 0
        v.setPadding(l + bars.left, t + (if (top) bars.top else 0), r + bars.right, b + maxOf(if (bottom) bars.bottom else 0, kb))
        w
    }
}

/** Every screen: edge to edge, and the app lock when it is switched on. */
open class BaseActivity : AppCompatActivity() {
    open val lockable = true

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
    }

    override fun onResume() {
        super.onResume()
        if (lockable && Lock.needed(this)) startActivity(Intent(this, LockActivity::class.java))
    }

    override fun onPause() {
        super.onPause()
        Lock.paused()
    }
}
