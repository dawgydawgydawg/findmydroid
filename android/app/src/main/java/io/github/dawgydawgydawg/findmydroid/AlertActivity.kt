package io.github.dawgydawgydawg.findmydroid

import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.RippleDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Full screen, over the lock screen: "this device is ringing / lost", with one big button to stop the siren.
 * Whoever reads it may be a stranger who found the device, so it says "device" and never assumes a phone.
 * Its colours are the same by day and by night.
 */
class AlertActivity : Activity() {
    companion object {
        const val EXTRA_MESSAGE = "message"
    }

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var ui: Ui
    private lateinit var root: FrameLayout
    private var counter: TextView? = null
    private var insets = intArrayOf(0, 0, 0, 0)
    private var shown: Any? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        ui = Ui(this)
        root = FrameLayout(this)
        root.setOnApplyWindowInsetsListener { _, i ->
            val bars = i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            val next = intArrayOf(bars.left, bars.top, bars.right, bars.bottom)
            if (!next.contentEquals(insets)) {
                insets = next
                shown = null
                refresh()
            }
            WindowInsets.CONSUMED
        }
        setContentView(root)
        window.setDecorFitsSystemWindows(false)
        @Suppress("DEPRECATION") run {
            window.statusBarColor = Color.TRANSPARENT
            window.navigationBarColor = Color.TRANSPARENT
        }
        window.isNavigationBarContrastEnforced = false // the page is one solid colour to the bottom edge
        refresh()
    }

    private val loop = object : Runnable {
        override fun run() {
            refresh()
            handler.postDelayed(this, 500)
        }
    }

    override fun onResume() {
        super.onResume()
        handler.post(loop)
    }

    override fun onPause() {
        handler.removeCallbacks(loop)
        super.onPause()
    }

    private fun stopRinging() {
        startService(Intent(this, GuardService::class.java).setAction(GuardService.ACTION_STOP_RING))
    }

    private fun refresh() {
        val prefs = Prefs(this)
        val svc = GuardService.instance
        val ringing = svc?.ringing == true
        if (!ringing && !prefs.lostMode) {
            finish()
            return
        }
        val owner = prefs.ownerName.ifBlank { "The owner" }
        val message = intent.getStringExtra(EXTRA_MESSAGE) ?: prefs.lostMessage.takeIf { prefs.lostMode && it.isNotBlank() }
        val state = listOf(ringing, prefs.lostMode, owner, message)
        if (state != shown) {
            shown = state
            counter = null
            root.removeAllViews()
            draw(ringing, prefs.lostMode, owner, message)
        }
        counter?.let {
            val since = svc?.ringingSince ?: 0L
            val s = if (since > 0) ((System.currentTimeMillis() - since) / 1000).coerceAtLeast(0) else 0
            val text = "%02d:%02d".format(s / 60, s % 60)
            if (it.text.toString() != text) it.text = text
        }
    }


    private fun LinearLayout.put(v: View, top: Int = 0, height: Int = WRAP_CONTENT, width: Int = MATCH_PARENT, gravity: Int = Gravity.NO_GRAVITY) =
        addView(v, LinearLayout.LayoutParams(width, height).apply { topMargin = ui.px(top); this.gravity = gravity })

    private fun LinearLayout.gap(weight: Float, least: Int = 12) =
        addView(View(this@AlertActivity).apply { minimumHeight = ui.px(least) }, LinearLayout.LayoutParams(1, 0, weight))

    private fun draw(ringing: Boolean, lost: Boolean, owner: String, message: String?) {
        // the page is near-black by day and by night, so the bar icons are always the light ones
        val both = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        window.insetsController?.setSystemBarsAppearance(0, both)
        root.setBackgroundColor(ui.dark)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(insets[0] + ui.px(24), insets[1] + ui.px(14), insets[2] + ui.px(24), insets[3] + ui.px(20))
        }
        if (ringing) call(col, lost, owner, message) else lost(col, owner, message)
        root.addView(col, MATCH_PARENT, MATCH_PARENT)
    }

    /**
     * Ringing is drawn like an incoming call: the owner in the middle with rings going out, their name,
     * and a round red button to end it.
     */
    private fun call(col: LinearLayout, lost: Boolean, owner: String, message: String?) {
        val on = Color.WHITE
        val name = Prefs(this).ownerName.trim()
        col.put(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(ui.cap("Find My Droid · ringing", on).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            counter = ui.cap("00:00", on).apply {
                fontFeatureSettings = "tnum"
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO // it changes every second
            }
            addView(counter)
        })
        col.addView(CallRings(this).apply {
            color = 0xFF0082C9.toInt()
            face = ui.face(700, 120)
            initials = name.split(' ', '.', '_', '-').filter { it.isNotBlank() }.let { p ->
                when {
                    p.isEmpty() -> ""
                    p.size == 1 -> p[0].take(1)
                    else -> p.first().take(1) + p.last().take(1)
                }
            }.uppercase()
            minimumHeight = ui.px(150)
        }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 3f).apply { topMargin = ui.px(10) })
        col.put(ui.oneLine(ui.title(owner, 30f, on).apply { gravity = Gravity.CENTER }, 30f, 18f), 14)
        col.put(ui.label(if (lost) "is looking for this lost device" else "is looking for this device", 16f, on, bold = true).apply { gravity = Gravity.CENTER; alpha = 0.85f }, 10)
        if (message != null) col.put(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = ui.shape(Color.TRANSPARENT, 0f, stroke = 0x59FFFFFF)
            setPadding(ui.px(16), ui.px(13), ui.px(16), ui.px(14))
            addView(ui.cap("Message from the owner", on).apply { alpha = 0.8f })
            addView(ui.label(message, 15f, on, bold = true).apply { setPadding(0, ui.px(7), 0, 0); maxLines = 5; ellipsize = TextUtils.TruncateAt.END; setLineSpacing(0f, 1.3f) })
        }, 22)
        col.gap(1f, 24)
        // the whole 100dp circle is the button: an 84dp red disc with a soft ring around it
        val soft = android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(ui.alpha(ui.alarm, 0x40)) }
        val disc = android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(ui.alarm) }
        val mask = android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(Color.WHITE) }
        col.put(FrameLayout(this).apply {
            background = RippleDrawable(ColorStateList.valueOf(0x66FFFFFF),
                android.graphics.drawable.LayerDrawable(arrayOf(soft, disc)).apply { setLayerInset(1, ui.px(8), ui.px(8), ui.px(8), ui.px(8)) }, mask)
            isClickable = true
            isFocusable = true
            contentDescription = "Stop ringing"
            addView(ui.icon(R.drawable.ic_stop, Color.WHITE, 40), FrameLayout.LayoutParams(ui.px(40), ui.px(40), Gravity.CENTER))
            setOnClickListener { stopRinging() }
        }, 0, ui.px(100), ui.px(100), Gravity.CENTER_HORIZONTAL)
        col.put(ui.cap("Stop ringing", on, strong = true).apply { gravity = Gravity.CENTER; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }, 8)
        col.put(ui.cap("Either volume button stops it too", on).apply { gravity = Gravity.CENTER; alpha = 0.7f }, 16)
    }

    /** Marked lost, not ringing: black, a small red tag, and the owner's message as the largest thing on the page. */
    private fun lost(col: LinearLayout, owner: String, message: String?) {
        val on = Color.WHITE
        col.put(TextView(this).apply {
            text = "Lost"
            typeface = ui.monoBold
            textSize = 11.5f
            isAllCaps = true
            letterSpacing = 0.12f
            includeFontPadding = false
            setTextColor(Color.WHITE)
            setBackgroundColor(ui.alarm)
            setPadding(ui.px(10), ui.px(7), ui.px(10), ui.px(7))
        }, 14, width = WRAP_CONTENT)
        col.put(ui.title("This device is lost", 40f, on).apply { typeface = ui.face(800, 125); maxLines = 3 }, 14)
        col.put(ui.cap("It belongs to $owner", on).apply { textSize = 12.5f; maxLines = 2 }, 18)
        col.put(View(this).apply { setBackgroundColor(on) }, 34, ui.px(1.5f).toInt())
        col.put(ui.cap(if (message != null) "Message from the owner" else "If you found it", on), 14)
        col.put(ui.label(message ?: "Please return it to $owner.", 25f, on, bold = true).apply {
            maxLines = 9
            ellipsize = TextUtils.TruncateAt.END
            setLineSpacing(0f, 1.25f)
        }, 12)
        col.gap(1f, 24)
        col.put(TextView(this).apply {
            text = "Close"
            gravity = Gravity.CENTER
            minHeight = ui.px(64)
            typeface = ui.monoBold
            textSize = 12f
            isAllCaps = true
            letterSpacing = 0.1f
            setTextColor(Color.WHITE)
            background = RippleDrawable(ColorStateList.valueOf(0x40FFFFFF), ui.shape(Color.TRANSPARENT, 6f, stroke = Color.WHITE), ui.shape(Color.WHITE, 6f))
            isClickable = true
            isFocusable = true
            setOnClickListener { finish() }
        })
    }

    // either volume key silences the siren
    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if ((keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || keyCode == KeyEvent.KEYCODE_VOLUME_UP) && GuardService.instance?.ringing == true) {
            stopRinging()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }
}
