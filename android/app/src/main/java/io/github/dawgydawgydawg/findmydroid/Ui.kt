package io.github.dawgydawgydawg.findmydroid

import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.SystemClock
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * The look of the app in one place: colours for day and night, and the few building blocks the screens are made of.
 * Quiet surfaces, one accent (Nextcloud's blue), status colours only on small marks, one set of line icons.
 */
class Ui(private val ctx: Context) {
    val night = (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    private val density = ctx.resources.displayMetrics.density

    val bg = if (night) 0xFF101214.toInt() else 0xFFFFFFFF.toInt()
    val surface = if (night) 0xFF1C1F23.toInt() else 0xFFF2F4F7.toInt()
    val line = if (night) 0xFF2C3036.toInt() else 0xFFE1E5EA.toInt()
    val text = if (night) 0xFFECEDEE.toInt() else 0xFF1B1C1F.toInt()
    val muted = if (night) 0xFFA3A8AE.toInt() else 0xFF5C6268.toInt()
    val accent = if (night) 0xFF3AA9EA.toInt() else 0xFF0077B8.toInt() // Nextcloud blue, tuned for contrast
    val onAccent = if (night) 0xFF00233A.toInt() else Color.WHITE
    val accentSoft = if (night) 0xFF10324A.toInt() else 0xFFE1F0F9.toInt()
    val onAccentSoft = if (night) 0xFFBFE3FA.toInt() else 0xFF00507D.toInt()
    val ok = if (night) 0xFF5CC97B.toInt() else 0xFF2A7F45.toInt()
    val warn = if (night) 0xFFF0B34A.toInt() else 0xFFA36200.toInt()
    val warnSoft = if (night) 0xFF3D2E0E.toInt() else 0xFFFBF0D9.toInt()
    val bad = if (night) 0xFFFF7A72.toInt() else 0xFFC62828.toInt()
    val badFill = 0xFFC62828.toInt() // red surfaces carry white text in both modes
    val badSoft = if (night) 0xFF45201E.toInt() else 0xFFFBE6E4.toInt()

    fun px(v: Int) = (v * density).toInt()
    fun px(v: Float) = v * density

    fun alpha(color: Int, a: Int) = (color and 0x00FFFFFF) or (a shl 24)

    val medium: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)

    fun label(s: CharSequence, size: Float = 16f, color: Int = text, bold: Boolean = false) = TextView(ctx).apply {
        text = s
        textSize = size
        setTextColor(color)
        if (bold) typeface = medium
        setLineSpacing(0f, 1.12f)
    }

    fun icon(res: Int, color: Int, size: Int = 24) = ImageView(ctx).apply {
        setImageResource(res)
        imageTintList = ColorStateList.valueOf(color)
        layoutParams = LinearLayout.LayoutParams(px(size), px(size))
    }

    fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = px(radius).toFloat()
    }

    /** [fill] with a touch ripple clipped to the same rounded shape */
    fun pressable(fill: Int, radius: Int, on: Int = text): Drawable =
        RippleDrawable(ColorStateList.valueOf(alpha(on, 0x29)), rounded(fill, radius), rounded(Color.WHITE, radius))

    enum class Look { FILLED, TONAL, DANGER, ON_DANGER, QUIET }

    /** A pill button; with [icon] the icon sits next to the label, centred together. */
    fun button(label: String, look: Look = Look.FILLED, icon: Int = 0, small: Boolean = false, big: Boolean = false, onClick: () -> Unit): View {
        val (fill, on) = when (look) {
            Look.FILLED -> accent to onAccent
            Look.TONAL -> accentSoft to onAccentSoft
            Look.DANGER -> badFill to Color.WHITE
            Look.ON_DANGER -> Color.WHITE to badFill
            Look.QUIET -> Color.TRANSPARENT to accent
        }
        return PillButton(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = pressable(fill, 100, on)
            minimumHeight = px(if (small) 40 else if (big) 68 else 52)
            setPadding(px(if (small) 18 else 22), 0, px(if (small) 18 else 22), 0)
            isClickable = true
            isFocusable = true
            contentDescription = label
            if (icon != 0) addView(icon(icon, on, if (big) 26 else 20).apply { (layoutParams as LinearLayout.LayoutParams).marginEnd = px(8) })
            addView(label(label, if (small) 14f else if (big) 20f else 16f, on, bold = true).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
            setOnClickListener { onClick() }
        }
    }

    /** A LinearLayout that screen readers announce as a button. */
    class PillButton(ctx: Context) : LinearLayout(ctx) {
        override fun getAccessibilityClassName(): CharSequence = Button::class.java.name
        override fun setEnabled(enabled: Boolean) {
            super.setEnabled(enabled)
            alpha = if (enabled) 1f else 0.4f
        }
    }

    /** small heading above a group */
    fun section(title: String) = label(title, 14f, muted, bold = true).apply {
        setPadding(px(4), px(28), px(4), px(10))
        isAccessibilityHeading = true
    }

    /** A rounded container; its rows are separated by hairlines. */
    fun group(vararg rows: View?): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(surface, 20)
        clipToOutline = true
        var first = true
        for (r in rows) {
            if (r == null) continue
            if (!first) addView(View(ctx).apply { setBackgroundColor(line) },
                LinearLayout.LayoutParams(MATCH_PARENT, px(1)).apply { marginStart = px(16); marginEnd = px(16) })
            addView(r, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            first = false
        }
    }

    /**
     * One row of a group: icon, title with an optional second line, and something at the end
     * (a chevron, a switch, a button). With [onClick] the whole row is a button.
     */
    fun row(
        icon: Int, title: CharSequence, sub: CharSequence? = null, trailing: View? = null,
        iconColor: Int = muted, titleColor: Int = text, onClick: (() -> Unit)? = null,
    ): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = px(if (sub == null) 56 else 68)
        setPadding(px(16), px(12), px(if (trailing is PillButton) 12 else 16), px(12))
        if (icon != 0) addView(icon(icon, iconColor).apply { (layoutParams as LinearLayout.LayoutParams).marginEnd = px(16) })
        addView(LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            addView(label(title, 16f, titleColor))
            if (sub != null) addView(label(sub, 14f, muted).apply { setPadding(0, px(2), 0, 0) })
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        if (trailing != null) addView(trailing, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = px(12) })
        if (onClick != null) {
            foreground = RippleDrawable(ColorStateList.valueOf(alpha(text, 0x1F)), null, rounded(Color.WHITE, 0))
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }
    }

    /** a filled notice with an icon: something is happening or needs a look */
    fun banner(icon: Int, fill: Int, on: Int, title: String, sub: String? = null, action: View? = null): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = rounded(fill, 20)
        setPadding(px(16), px(14), px(if (action != null) 12 else 16), px(14))
        addView(icon(icon, on).apply { (layoutParams as LinearLayout.LayoutParams).marginEnd = px(14) })
        addView(LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            addView(label(title, 16f, on, bold = true))
            if (sub != null) addView(label(sub, 14f, on).apply { alpha = 0.85f; setPadding(0, px(2), 0, 0) })
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        if (action != null) addView(action, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = px(12) })
        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(12) }
    }

    fun space(h: Int) = View(ctx).apply { layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, px(h)) }
}

/**
 * The app's mark: a phone in a disc that sends out rings, like the launcher icon. The rings move while the phone
 * is connected (or ringing) and stand still otherwise. Drawn in one colour that says how things are.
 */
class BeaconView(ctx: Context) : View(ctx) {
    enum class Rings { PULSE, STILL, NONE }

    var color: Int = Color.GRAY
        set(v) { field = v; invalidate() }
    var onColor: Int = Color.WHITE
        set(v) { field = v; mark?.setTint(v); invalidate() }
    var rings: Rings = Rings.STILL
        set(v) { field = v; invalidate() }
    /** how long one ring takes to travel outwards */
    var periodMs = 2800L

    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var mark: Drawable? = null
    private val born = SystemClock.uptimeMillis()
    private val animated = Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f

    fun setIcon(res: Int) {
        mark = context.getDrawable(res)?.mutate()?.apply { setTint(onColor) }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val core = minOf(width, height) * 0.21f
        val reach = minOf(width, height) / 2f - density
        if (rings != Rings.NONE) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 1.5f * density
            val moving = rings == Rings.PULSE && animated
            val t = if (moving) ((SystemClock.uptimeMillis() - born) % periodMs) / periodMs.toFloat() else 0.18f
            for (i in 0 until 3) {
                val p = (t + i / 3f) % 1f
                val fade = (1f - p) * (1f - p)
                paint.color = color
                paint.alpha = (fade * (if (moving) 150 else 110)).toInt()
                canvas.drawCircle(cx, cy, core + p * (reach - core), paint)
            }
            if (moving) postInvalidateOnAnimation()
        }
        paint.style = Paint.Style.FILL
        paint.color = color
        paint.alpha = 255
        canvas.drawCircle(cx, cy, core, paint)
        mark?.let {
            val half = (core * 0.52f).toInt()
            it.setBounds(cx.toInt() - half, cy.toInt() - half, cx.toInt() + half, cy.toInt() + half)
            it.draw(canvas)
        }
    }
}
