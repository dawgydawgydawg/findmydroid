package io.github.dawgydawgydawg.findmydroid

import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * The look of the app in one place: colours for day and night, type, and the building blocks the screens are made of.
 * Square corners, wide capitals for the big words, typewriter capitals for labels. Three colours have fixed jobs:
 * green = connected, red = not connected or failed, blue = things you do. Everything else is ink on the page.
 * Everything is a plain framework view built in code, so the app needs no UI library.
 */
class Ui(private val ctx: Context) {
    val night = (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    private val density = ctx.resources.displayMetrics.density

    fun px(v: Int) = (v * density).toInt()
    fun px(v: Float) = v * density
    fun alpha(color: Int, a: Int) = (color and 0x00FFFFFF) or (a shl 24)
    private fun c(day: Long, nightValue: Long) = (if (night) nightValue else day).toInt()

    // ------------------------------------------------------------ colour
    val bg = c(0xFFFFFFFF, 0xFF0B0F12)
    val ink = c(0xFF0B0F12, 0xFFF3F5F6)
    val muted = c(0xFF59636B, 0xFF9BA6AE)
    val line = alpha(ink, if (night) 0x2B else 0x24)

    /** Nextcloud's blue, a shade deeper so that small white type on it keeps a 4.5:1 contrast */
    val blue = 0xFF0078BC.toInt()
    /** connected, done, on: drawn on the page */
    val up = c(0xFF0F9D50, 0xFF1FD47A)
    /** not connected, failed: drawn on the page */
    val down = c(0xFFD92D2D, 0xFFFF5A52)
    /** what sits on a filled [up] shape */
    val onUp = c(0xFFFFFFFF, 0xFF0B0F12)
    /** a red block with white type on it: a failure notice, the button that unpairs or hangs up */
    val alarm = 0xFFD92D2D.toInt()
    /** a block that says nothing about state: the lost-mode notice */
    val neutral = c(0xFF0B0F12, 0xFF232A30)
    /** dark type on a white shape */
    val dark = 0xFF0B0F12.toInt()

    // -------------------------------------------------------------- type
    private companion object {
        val faces = HashMap<String, Typeface>()
    }

    /** Archivo at a weight (100..900) and width (62..125) */
    fun face(weight: Int, width: Int): Typeface = synchronized(faces) {
        faces.getOrPut("a$weight/$width") {
            val font = android.graphics.fonts.Font.Builder(ctx.resources, R.font.archivo)
                .setFontVariationSettings("'wght' $weight, 'wdth' $width").build()
            Typeface.CustomFallbackBuilder(android.graphics.fonts.FontFamily.Builder(font).build()).build()
        }
    }

    val mono: Typeface get() = synchronized(faces) { faces.getOrPut("m5") { ctx.resources.getFont(R.font.plexmono_medium) } }
    val monoBold: Typeface get() = synchronized(faces) { faces.getOrPut("m6") { ctx.resources.getFont(R.font.plexmono_semibold) } }
    private val medium: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)

    /** body text, in the system font */
    fun label(s: CharSequence, size: Float = 16f, color: Int = ink, bold: Boolean = false) = TextView(ctx).apply {
        text = s
        textSize = size
        setTextColor(color)
        if (bold) typeface = medium
        setLineSpacing(0f, 1.12f)
    }

    /** the big words, in wide capitals */
    fun title(s: CharSequence, size: Float, color: Int = ink) = TextView(ctx).apply {
        text = s
        textSize = size
        setTextColor(color)
        includeFontPadding = false
        typeface = face(700, 125)
        isAllCaps = true
        letterSpacing = -0.015f
        setLineSpacing(0f, 0.98f)
        isAccessibilityHeading = true
    }

    /** a title that must stay on one line: it shrinks instead of wrapping */
    fun oneLine(v: TextView, max: Float, min: Float = 18f) = v.apply {
        maxLines = 1
        setAutoSizeTextTypeUniformWithConfiguration(min.toInt(), max.toInt(), 1, TypedValue.COMPLEX_UNIT_SP)
    }

    /** a headline that keeps its capitalisation: sheet titles */
    fun heading(s: CharSequence, size: Float, color: Int = ink) = TextView(ctx).apply {
        text = s
        textSize = size
        setTextColor(color)
        includeFontPadding = false
        typeface = face(700, 118)
        letterSpacing = -0.015f
        setLineSpacing(0f, 1.02f)
        isAccessibilityHeading = true
    }

    /** times, counts and short values */
    fun figure(s: CharSequence, size: Float, color: Int = ink) = TextView(ctx).apply {
        text = s
        textSize = size
        setTextColor(color)
        includeFontPadding = false
        typeface = face(600, 112)
        letterSpacing = -0.01f
        fontFeatureSettings = "tnum"
    }

    /** a small label in typewriter capitals */
    fun cap(s: CharSequence, color: Int = muted, strong: Boolean = false) = TextView(ctx).apply {
        text = s
        setTextColor(color)
        typeface = if (strong) monoBold else mono
        textSize = 11f
        isAllCaps = true
        letterSpacing = 0.09f
        setLineSpacing(0f, 1.25f)
    }

    fun icon(res: Int, color: Int, size: Int = 24) = ImageView(ctx).apply {
        setImageResource(res)
        imageTintList = ColorStateList.valueOf(color)
        layoutParams = LinearLayout.LayoutParams(px(size), px(size))
    }

    // ------------------------------------------------------------- shape

    /** a filled or outlined rectangle; [radius] and [strokeDp] in dp */
    fun shape(fill: Int, radius: Float, stroke: Int = 0, strokeDp: Float = 1.5f) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = px(radius)
        if (stroke != 0) setStroke(px(strokeDp).toInt().coerceAtLeast(1), stroke)
    }

    private fun ripple(on: Int, content: Drawable?, mask: Drawable): Drawable =
        RippleDrawable(ColorStateList.valueOf(alpha(on, 0x2E)), content, mask)

    // ------------------------------------------------------------ buttons

    enum class Kind { PRIMARY, SECONDARY, GO, DANGER, ON_BLOCK }

    /** A LinearLayout that screen readers announce as a button. */
    class BlockButton(ctx: Context) : LinearLayout(ctx) {
        override fun getAccessibilityClassName(): CharSequence = Button::class.java.name
        override fun setEnabled(enabled: Boolean) {
            super.setEnabled(enabled)
            alpha = if (enabled) 1f else 0.4f
        }
    }

    /** A button: a rectangle with typewriter capitals. [small] ones look 40dp tall but still take a 48dp touch. */
    fun button(label: String, kind: Kind = Kind.PRIMARY, icon: Int = 0, small: Boolean = false, onClick: () -> Unit): View {
        val fill: Int
        val on: Int
        var stroke = 0
        when (kind) {
            Kind.PRIMARY -> { fill = ink; on = bg }
            Kind.SECONDARY -> { fill = Color.TRANSPARENT; on = ink; stroke = ink }
            Kind.GO -> { fill = blue; on = Color.WHITE }
            Kind.DANGER -> { fill = alarm; on = Color.WHITE }
            Kind.ON_BLOCK -> { fill = Color.WHITE; on = dark }
        }
        val pad = if (small) px(4) else 0
        return BlockButton(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = InsetDrawable(ripple(on, shape(fill, 4f, stroke), shape(Color.WHITE, 4f)), 0, pad, 0, pad)
            minimumHeight = px(if (small) 40 else 48) + 2 * pad
            setPadding(px(if (small) 14 else 18), 0, px(if (small) 14 else 18), 0)
            isClickable = true
            isFocusable = true
            contentDescription = label
            if (icon != 0) addView(icon(icon, on, 17).apply { (layoutParams as LinearLayout.LayoutParams).marginEnd = px(8) })
            addView(TextView(ctx).apply {
                text = label
                setTextColor(on)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                includeFontPadding = false
                isAllCaps = true
                typeface = monoBold
                textSize = if (small) 11f else 12f
                letterSpacing = 0.08f
            })
            setOnClickListener { onClick() }
        }
    }

    /** two buttons side by side: the one that goes on is wider */
    fun buttonRow(back: View, go: View): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        addView(back, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginEnd = px(4) })
        addView(go, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1.4f).apply { marginStart = px(4) })
    }

    // --------------------------------------------------------------- rows

    /** Rows that belong together: hairlines between them and, with [rule], a firm rule on top. */
    fun rows(vararg rows: View?, rule: Boolean = true): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        val list = rows.filterNotNull()
        addView(View(ctx).apply { setBackgroundColor(if (rule) ink else line) }, LinearLayout.LayoutParams(MATCH_PARENT, if (rule) px(1.5f).toInt() else px(1)))
        list.forEachIndexed { i, r ->
            if (i > 0) addView(View(ctx).apply { setBackgroundColor(line) }, LinearLayout.LayoutParams(MATCH_PARENT, px(1)))
            if (r.isClickable) r.foreground = ripple(ink, null, ColorDrawable(Color.WHITE))
            addView(r, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
        if (list.isNotEmpty()) addView(View(ctx).apply { setBackgroundColor(line) }, LinearLayout.LayoutParams(MATCH_PARENT, px(1)))
    }

    /**
     * One row: a small capital title with an optional second line, and something at the end (an arrow, a toggle,
     * a button). With [onClick] the whole row is a button.
     */
    fun row(title: CharSequence, sub: CharSequence? = null, trailing: View? = null, color: Int = ink, onClick: (() -> Unit)? = null): LinearLayout =
        LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = px(50)
            setPadding(0, px(11), 0, px(11))
            addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                addView(cap(title, color))
                if (sub != null) addView(label(sub, 13.5f, muted).apply { setPadding(0, px(5), 0, 0) })
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            if (trailing != null) addView(trailing, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = px(12) })
            if (onClick != null) {
                isClickable = true
                isFocusable = true
                setOnClickListener { onClick() }
            }
        }

    /** label and value, for the facts on a sheet */
    private fun fact(name: String, value: CharSequence): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = px(44)
        setPadding(0, px(6), 0, px(6)) // only shows when the value runs over two lines
        addView(cap(name), LinearLayout.LayoutParams(px(104), WRAP_CONTENT))
        addView(label(value, 15f, ink, bold = true), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        contentDescription = "$name: $value"
    }

    /** the facts on a sheet, as one group */
    fun facts(vararg pairs: Pair<String, CharSequence>): View = rows(*pairs.map { fact(it.first, it.second) }.toTypedArray(), rule = false)

    fun toggle(on: Boolean): View = Toggle(ctx, on, up, ink)

    /** a filled notice: something is happening or needs a look */
    fun banner(icon: Int, fill: Int, title: String, sub: String? = null, action: View? = null): LinearLayout = LinearLayout(ctx).apply {
        val on = Color.WHITE
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = shape(fill, 4f)
        setPadding(px(16), px(13), px(if (action != null) 10 else 16), px(13))
        addView(icon(icon, on, 22).apply { (layoutParams as LinearLayout.LayoutParams).marginEnd = px(14) })
        addView(LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            addView(cap(title, on, strong = true).apply { textSize = 12f })
            if (sub != null) addView(label(sub, 14f, on).apply { setPadding(0, px(4), 0, 0) })
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        if (action != null) addView(action, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = px(12) })
    }

    fun space(h: Int) = View(ctx).apply { minimumHeight = px(h) }

    // ------------------------------------------------------------- sheets

    class Sheet(val dialog: Dialog, private val body: LinearLayout) {
        fun add(v: View, top: Int = 0) {
            val d = v.resources.displayMetrics.density
            body.addView(v, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = (top * d).toInt() })
        }
        fun show() = dialog.show()
        fun dismiss() = dialog.dismiss()
    }

    /**
     * A sheet that rises from the bottom edge, with a blue rule on top. It replaces Android's stock pop-ups.
     * Back and a tap outside close it unless [cancelable] is false.
     */
    fun sheet(kicker: String, title: String, cancelable: Boolean = true): Sheet {
        val dialog = Dialog(ctx, R.style.Sheet)
        val body = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val frame = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        frame.setBackgroundColor(bg)
        frame.addView(View(ctx).apply { setBackgroundColor(blue) }, LinearLayout.LayoutParams(MATCH_PARENT, px(6)))
        body.setPadding(px(24), px(22), px(24), px(28))
        body.addView(cap(kicker))
        body.addView(heading(title, 27f), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(12); bottomMargin = px(18) })
        frame.addView(ScrollView(ctx).apply { addView(body, MATCH_PARENT, WRAP_CONTENT) }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        // The window covers the whole screen so that the sheet's own colour runs under the navigation bar;
        // its content stays above the bar and above the keyboard. A tap above the sheet is a tap outside it.
        frame.isClickable = true // taps on the sheet itself do not fall through to the backdrop
        val backdrop = FrameLayout(ctx).apply {
            addView(frame, FrameLayout.LayoutParams(minOf(ctx.resources.displayMetrics.widthPixels, px(560)), WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
            if (cancelable) setOnClickListener { dialog.cancel() }
        }
        backdrop.setOnApplyWindowInsetsListener { v, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
            v.setPadding(0, bars.top, 0, 0)
            frame.setPadding(bars.left, 0, bars.right, bars.bottom)
            WindowInsets.CONSUMED
        }
        dialog.setContentView(backdrop)
        dialog.setCancelable(cancelable)
        dialog.setCanceledOnTouchOutside(cancelable)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(MATCH_PARENT, MATCH_PARENT)
            setDecorFitsSystemWindows(false)
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            @Suppress("DEPRECATION") run { statusBarColor = Color.TRANSPARENT; navigationBarColor = Color.TRANSPARENT }
            isNavigationBarContrastEnforced = false
            insetsController?.setSystemBarsAppearance(if (night) 0 else WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
                WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS)
        }
        return Sheet(dialog, body)
    }

    /** the small print on a sheet */
    fun note(s: CharSequence) = label(s, 14f, muted).apply { setLineSpacing(0f, 1.2f) }
}
