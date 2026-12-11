package io.github.dawgydawgydawg.findmydroid

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.widget.LinearLayout
import android.widget.TextView

/** Full screen, over the lock screen: "this phone is ringing / lost", with one big button to stop the siren. */
class AlertActivity : Activity() {
    companion object {
        const val EXTRA_MESSAGE = "message"
        private const val RED = 0xFFB3261E.toInt()
        private const val DARK = 0xFF101214.toInt()
    }

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var ui: Ui
    private lateinit var root: LinearLayout
    private lateinit var beacon: BeaconView
    private lateinit var title: TextView
    private lateinit var body: TextView
    private lateinit var hint: TextView
    private lateinit var stop: View
    private lateinit var close: View
    private var shown: Any? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        ui = Ui(this)
        beacon = BeaconView(this).apply { color = Color.WHITE; periodMs = 1500 }
        title = ui.label("", 30f, Color.WHITE, bold = true).apply { gravity = Gravity.CENTER; isAccessibilityHeading = true }
        body = ui.label("", 20f, Color.WHITE).apply { gravity = Gravity.CENTER; alpha = 0.92f }
        hint = ui.label("Either volume button stops it too.", 14f, Color.WHITE).apply { gravity = Gravity.CENTER; alpha = 0.75f }
        stop = ui.button("Stop ringing", Ui.Look.ON_DANGER, R.drawable.ic_stop, big = true) {
            startService(Intent(this, GuardService::class.java).setAction(GuardService.ACTION_STOP_RING))
        }
        close = ui.label("Close", 16f, Color.WHITE, bold = true).apply {
            gravity = Gravity.CENTER
            minHeight = ui.px(52)
            background = ui.pressable(ui.alpha(Color.WHITE, 0x24), 100, Color.WHITE)
            setOnClickListener { finish() }
        }
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            addView(View(this@AlertActivity), LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            addView(beacon, LinearLayout.LayoutParams(ui.px(232), ui.px(232)))
            addView(title, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = ui.px(8) })
            addView(body, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = ui.px(12) })
            addView(View(this@AlertActivity), LinearLayout.LayoutParams(MATCH_PARENT, 0, 1.4f))
            addView(stop, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(hint, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = ui.px(14) })
            addView(close, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
        root.setOnApplyWindowInsetsListener { _, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            root.setPadding(bars.left + ui.px(28), bars.top + ui.px(28), bars.right + ui.px(28), bars.bottom + ui.px(28))
            WindowInsets.CONSUMED
        }
        setContentView(root)
        window.setDecorFitsSystemWindows(false)
        @Suppress("DEPRECATION") run {
            window.statusBarColor = Color.TRANSPARENT
            window.navigationBarColor = Color.TRANSPARENT
        }
        window.insetsController?.setSystemBarsAppearance(0,
            android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS)
        refresh()
    }

    private val loop = object : Runnable {
        override fun run() {
            refresh()
            handler.postDelayed(this, 700)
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

    private fun refresh() {
        val prefs = Prefs(this)
        val ringing = GuardService.instance?.ringing == true
        if (!ringing && !prefs.lostMode) {
            finish()
            return
        }
        val owner = prefs.ownerName.ifBlank { "The owner" }
        val message = intent.getStringExtra(EXTRA_MESSAGE) ?: prefs.lostMessage.takeIf { prefs.lostMode && it.isNotBlank() }
        val state = listOf(ringing, prefs.lostMode, owner, message)
        if (state == shown) return
        shown = state

        val fill = if (ringing) RED else DARK
        root.setBackgroundColor(fill)
        beacon.onColor = fill
        beacon.rings = if (ringing) BeaconView.Rings.PULSE else BeaconView.Rings.STILL
        beacon.setIcon(if (ringing) R.drawable.ic_sound else R.drawable.ic_lock)
        title.text = when {
            prefs.lostMode -> "This phone is lost"
            else -> "$owner is looking for this phone"
        }
        body.text = message ?: if (prefs.lostMode) "If you found it, please return it to $owner." else "It rings until someone stops it."
        stop.visibility = if (ringing) View.VISIBLE else View.GONE
        hint.visibility = stop.visibility
        close.visibility = if (ringing) View.GONE else View.VISIBLE
    }

    // either volume key silences the siren
    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if ((keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || keyCode == KeyEvent.KEYCODE_VOLUME_UP) && GuardService.instance?.ringing == true) {
            startService(Intent(this, GuardService::class.java).setAction(GuardService.ACTION_STOP_RING))
            return true
        }
        return super.onKeyDown(keyCode, event)
    }
}
