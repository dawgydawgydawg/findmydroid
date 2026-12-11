package io.github.dawgydawgydawg.findmydroid

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.provider.Settings
import android.view.View
import kotlin.math.cos

/**
 * The status picture: this device on the left, the server on the right and the link between them.
 * A solid line with a ticked square when the link holds, a broken line with a crossed square when it does not,
 * a broken line with an empty square while it is being set up. The whole picture is drawn in [color]
 * (green, red or grey: it is the one place the status colour shows); [tick] is the colour of the tick.
 */
class LinkPicture(ctx: Context) : View(ctx) {
    enum class State { HOLDS, BROKEN, WAITING }

    var state = State.HOLDS
        set(v) { field = v; invalidate() }
    var color: Int = 0xFF000000.toInt()
        set(v) { field = v; invalidate() }
    var tick: Int = 0xFFFFFFFF.toInt()
        set(v) { field = v; invalidate() }

    private val d = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.SQUARE; strokeJoin = Paint.Join.MITER }
    private val dashes = DashPathEffect(floatArrayOf(3 * d, 11 * d), 0f)
    private val path = Path()
    private val cloud: Drawable? = ctx.getDrawable(R.drawable.link_cloud)?.mutate()

    override fun onMeasure(widthSpec: Int, heightSpec: Int) =
        setMeasuredDimension(getDefaultSize(suggestedMinimumWidth, widthSpec), (56 * d).toInt())

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val mid = w / 2f
        fun stroke(width: Float, c: Int = color) { paint.style = Paint.Style.STROKE; paint.strokeWidth = width * d; paint.color = c; paint.pathEffect = null }

        // this device
        stroke(3f)
        canvas.drawRoundRect(2 * d, 3 * d, 30 * d, 53 * d, 3 * d, 3 * d, paint)
        canvas.drawLine(12 * d, 45 * d, 20 * d, 45 * d, paint)

        // the server
        cloud?.let {
            val size = (62.4f * d).toInt()
            val left = (w - 57.5f * d).toInt()
            it.setTint(color)
            it.setBounds(left, (-4 * d).toInt(), left + size, (-4 * d).toInt() + size)
            it.draw(canvas)
        }

        // the link between them
        stroke(3f)
        if (state != State.HOLDS) paint.pathEffect = dashes
        path.rewind()
        path.moveTo(42 * d, 28 * d); path.lineTo(mid - 26 * d, 28 * d)
        path.moveTo(mid + 26 * d, 28 * d); path.lineTo(w - 63 * d, 28 * d)
        canvas.drawPath(path, paint)

        // how it is doing
        when (state) {
            State.HOLDS -> {
                paint.style = Paint.Style.FILL; paint.color = color; paint.pathEffect = null
                canvas.drawRect(mid - 22 * d, 6 * d, mid + 22 * d, 50 * d, paint)
                stroke(4f, tick)
                path.rewind()
                path.moveTo(mid - 10 * d, 29 * d); path.lineTo(mid - 3 * d, 36 * d); path.lineTo(mid + 11 * d, 21 * d)
                canvas.drawPath(path, paint)
            }
            State.BROKEN -> {
                stroke(3f)
                canvas.drawRect(mid - 20.5f * d, 7.5f * d, mid + 20.5f * d, 48.5f * d, paint)
                stroke(4f)
                canvas.drawLine(mid - 8 * d, 20 * d, mid + 8 * d, 36 * d, paint)
                canvas.drawLine(mid + 8 * d, 20 * d, mid - 8 * d, 36 * d, paint)
            }
            State.WAITING -> {
                stroke(3f)
                canvas.drawRect(mid - 20.5f * d, 7.5f * d, mid + 20.5f * d, 48.5f * d, paint)
            }
        }
    }
}

/**
 * The picture on the ringing screen, drawn like an incoming call: three discs going out from a solid one
 * that carries the caller's initials. The discs pulse outward gently while Android's animations are on.
 */
class CallRings(ctx: Context) : View(ctx) {
    var color: Int = 0xFF0082C9.toInt()
        set(v) { field = v; invalidate() }
    var initials: String = ""
        set(v) { field = v; invalidate() }
    var face: Typeface? = null
        set(v) { field = v; text.typeface = v; invalidate() }

    private val d = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); textAlign = Paint.Align.CENTER }
    private val fallback: Drawable? = ctx.getDrawable(R.drawable.ic_sound)?.mutate()?.apply { setTint(0xFFFFFFFF.toInt()) }
    private val born = SystemClock.uptimeMillis()
    private val animated = Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f

    override fun onDraw(canvas: Canvas) {
        // 312dp across at most, with room left for the pulse; it sits at the bottom of its space, next to the name under it
        val room = minOf(minOf(width, height) / 2f, 156 * d)
        val reach = room / 1.05f
        val cx = width / 2f
        val cy = height - room
        val t = if (animated) ((SystemClock.uptimeMillis() - born) % 2600L) / 2600f else 0f
        val sizes = floatArrayOf(1f, 232f / 312f, 156f / 312f)
        val shades = intArrayOf(0x29, 0x4D, 0x8C) // 16 %, 30 %, 55 %
        paint.color = color
        for (i in sizes.indices) {
            // the pulse starts in the middle and reaches the outer disc last
            val phase = (t - (2 - i) * 0.14f + 1f) % 1f
            val wave = if (animated) 0.5f - 0.5f * cos(2 * Math.PI * phase).toFloat() else 0f
            paint.alpha = (shades[i] * (1f - 0.3f * wave)).toInt()
            canvas.drawCircle(cx, cy, reach * sizes[i] * (1f + 0.05f * wave), paint)
        }
        paint.alpha = 255
        val core = reach * 96f / 312f
        canvas.drawCircle(cx, cy, core, paint)
        if (initials.isNotBlank()) {
            text.textSize = core * 0.62f
            canvas.drawText(initials, cx, cy - (text.descent() + text.ascent()) / 2f, text)
        } else fallback?.let {
            val half = (core * 0.42f).toInt()
            it.setBounds(cx.toInt() - half, cy.toInt() - half, cx.toInt() + half, cy.toInt() + half)
            it.draw(canvas)
        }
        if (animated) postInvalidateOnAnimation()
    }
}

/** An on/off mark for a settings row: a square switch. The row is the control; this only shows the state. */
class Toggle(ctx: Context, private val on: Boolean, private val onColor: Int, private val ink: Int) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val d = resources.displayMetrics.density
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension((40 * d).toInt(), (22 * d).toInt())
    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val s = 1.5f * d
        if (on) {
            paint.style = Paint.Style.FILL
            paint.color = onColor
            canvas.drawRect(s / 2, s / 2, w - s / 2, h - s / 2, paint)
        }
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = s
        paint.color = ink
        canvas.drawRect(s / 2, s / 2, w - s / 2, h - s / 2, paint)
        val knob = h - s
        val x = if (on) w - knob - s / 2 else s / 2
        if (on) {
            paint.style = Paint.Style.FILL
            paint.color = 0xFFFFFFFF.toInt()
            canvas.drawRect(x, s / 2, x + knob, h - s / 2, paint)
            paint.style = Paint.Style.STROKE
            paint.color = ink
        }
        canvas.drawRect(x, s / 2, x + knob, h - s / 2, paint)
    }
}
