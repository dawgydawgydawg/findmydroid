package io.github.dawgydawgydawg.findmydroid

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/** Full screen, over the lock screen: "this phone is ringing / lost", with a big STOP button. */
class AlertActivity : Activity() {
    companion object {
        const val EXTRA_MESSAGE = "message"
    }

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var title: TextView
    private lateinit var body: TextView
    private lateinit var stop: Button
    private lateinit var close: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        val dp = resources.displayMetrics.density
        title = TextView(this).apply {
            textSize = 30f; setTypeface(typeface, Typeface.BOLD); setTextColor(Color.WHITE); gravity = Gravity.CENTER
        }
        body = TextView(this).apply {
            textSize = 20f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            setPadding(0, (24 * dp).toInt(), 0, (32 * dp).toInt())
        }
        stop = Button(this).apply {
            text = "STOP RINGING"
            textSize = 24f
            minHeight = (88 * dp).toInt()
            setOnClickListener {
                startService(Intent(this@AlertActivity, GuardService::class.java).setAction(GuardService.ACTION_STOP_RING))
            }
        }
        close = Button(this).apply {
            text = "Close"
            setOnClickListener { finish() }
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding((28 * dp).toInt(), (28 * dp).toInt(), (28 * dp).toInt(), (28 * dp).toInt())
            addView(title, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(body, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(stop, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(close, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = (16 * dp).toInt() })
        })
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
        val owner = prefs.ownerName.ifBlank { "The owner" }
        window.decorView.setBackgroundColor(if (ringing) Color.rgb(176, 0, 32) else Color.rgb(20, 20, 24))
        if (ringing) {
            title.text = "Find My Droid"
            body.text = intent.getStringExtra(EXTRA_MESSAGE) ?: "$owner is looking for this phone."
            stop.visibility = android.view.View.VISIBLE
        } else if (prefs.lostMode) {
            title.text = "This phone is lost"
            body.text = prefs.lostMessage.ifBlank { "If you found it, please return it to $owner." }
            stop.visibility = android.view.View.GONE
        } else {
            finish()
        }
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
