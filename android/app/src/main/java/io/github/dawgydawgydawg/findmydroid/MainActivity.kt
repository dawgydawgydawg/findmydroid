package io.github.dawgydawgydawg.findmydroid

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.NotificationManager
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.text.format.DateUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import org.json.JSONObject

/** Setup screen: pairing, the permission checklist, and a test ring. */
class MainActivity : Activity() {
    private lateinit var prefs: Prefs
    private lateinit var content: LinearLayout
    private val main = Handler(Looper.getMainLooper())
    private val dp by lazy { resources.displayMetrics.density }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (20 * dp).toInt()
            setPadding(pad, pad, pad, pad)
        }
        setContentView(ScrollView(this).apply {
            fitsSystemWindows = true
            addView(content, MATCH_PARENT, WRAP_CONTENT)
        })
        // the DayNight theme leaves white status bar icons on its light background: use dark icons in light mode
        val night = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        val lightBars = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
            android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        window.insetsController?.setSystemBarsAppearance(if (night) 0 else lightBars, lightBars)
        handlePairIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handlePairIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        GuardService.onChange = { main.post { render() } }
        render()
        main.postDelayed(ticker, 5000)
    }

    override fun onPause() {
        GuardService.onChange = null
        main.removeCallbacks(ticker)
        super.onPause()
    }

    private val ticker = object : Runnable {
        override fun run() { render(); main.postDelayed(this, 5000) }
    }

    // --------------------------------------------------------------- UI

    private fun text(s: CharSequence, size: Float = 16f, bold: Boolean = false, muted: Boolean = false) =
        TextView(this).apply {
            text = s
            textSize = size
            if (bold) setTypeface(typeface, Typeface.BOLD)
            if (muted) alpha = 0.7f
            setPadding(0, (4 * dp).toInt(), 0, (4 * dp).toInt())
        }

    private fun button(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        setOnClickListener { onClick() }
    }

    /** A web link: underlined, in the theme's link colour, opens the browser. */
    private fun link(label: String, url: String) = TextView(this).apply {
        text = android.text.SpannableString(label).apply {
            setSpan(android.text.style.UnderlineSpan(), 0, label.length, 0)
        }
        textSize = 16f
        setTextColor(linkTextColors)
        minHeight = (48 * dp).toInt()
        gravity = Gravity.CENTER_VERTICAL
        contentDescription = "$label, opens in the browser"
        setOnClickListener { openUrl(url) }
    }

    private fun openUrl(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: android.content.ActivityNotFoundException) {
            toast("No browser found to open $url")
        }
    }

    /** Project and store pages, at the bottom of both screens. */
    private fun aboutSection() {
        content.addView(space())
        content.addView(text("About", 19f, bold = true))
        content.addView(text("Find My Droid ${BuildConfig.VERSION_NAME}. Free software (AGPL-3.0).", 14f, muted = true))
        content.addView(link("Project page and help (GitHub)", Links.GITHUB))
        Links.NEXTCLOUD_STORE?.let { content.addView(link("Find My Droid in the Nextcloud app store", it)) }
        Links.FDROID?.let { content.addView(link("Find My Droid on F-Droid", it)) }
    }

    private fun space(h: Int = 16) = View(this).apply { minimumHeight = (h * dp).toInt() }

    private fun render() {
        content.removeAllViews()

        if (!prefs.paired) {
            content.addView(text("Not paired yet.", 18f, bold = true))
            content.addView(text("This app works together with your own Nextcloud server, which needs the Find My Droid app " +
                "(Nextcloud admin: Apps → search “Find My Droid”). You then find and ring this phone from Nextcloud in a browser."))
            content.addView(space(8))
            content.addView(text("To pair: in Nextcloud open Find My Droid → Add phone, then scan the pairing code with the camera (or tap the pairing link on this phone)."))
            content.addView(button("Paste pairing link") { pasteLink() })
            prefs.lastError?.let { content.addView(text(it, muted = true)) }
            aboutSection()
            return
        }

        // status
        val running = GuardService.instance != null
        content.addView(text("“${prefs.deviceName}” on ${prefs.serverHost}", 17f, bold = true))
        if (prefs.ownerName.isNotBlank()) content.addView(text("Owner: ${prefs.ownerName}", muted = true))
        val contact = when {
            prefs.lastContact <= 0 -> "not yet"
            System.currentTimeMillis() - prefs.lastContact < 60_000 -> "just now"
            else -> DateUtils.getRelativeTimeSpanString(prefs.lastContact).toString()
        }
        val status = when {
            prefs.lastError != null -> "⚠ ${prefs.lastError}"
            prefs.instant && running -> "✓ Connected. Nextcloud can ring this phone instantly."
            prefs.instant -> "Starting the connection…"
            else -> "Battery saver: checks in every 15 minutes."
        }
        content.addView(text(status))
        content.addView(text("Last contact with Nextcloud: $contact", 14f, muted = true))
        Links.nextcloudPage(prefs.api, prefs.token)?.let { url ->
            content.addView(link("Open this phone in Nextcloud", url))
        }
        GuardService.instance?.let { s ->
            if (s.ringing) content.addView(button("■ Stop ringing") { startService(Intent(this, GuardService::class.java).setAction(GuardService.ACTION_STOP_RING)) })
            if (s.tracking) content.addView(text("Sharing live location now.", bold = true))
        }
        if (prefs.lostMode) content.addView(text("Lost mode is ON. Turn it off from Nextcloud.", bold = true))

        // checklist
        content.addView(space())
        content.addView(text("Setup checklist", 19f, bold = true))
        val pm = getSystemService(PowerManager::class.java)
        val nm = getSystemService(NotificationManager::class.java)
        check("Notifications", granted(Manifest.permission.POST_NOTIFICATIONS),
            "Needed for the stop button and the lost-mode screen.") {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        check("Location", Locator.hasFine(this), "Choose “Precise”.") {
            requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), 2)
        }
        check("Location: Allow all the time", Locator.hasBackground(this),
            "So the phone can say where it is while it's in a pocket or behind a sofa.", enabled = Locator.hasFine(this)) {
            requestPermissions(arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION), 3)
        }
        check("Battery: Unrestricted", pm.isIgnoringBatteryOptimizations(packageName),
            "Otherwise Android pauses the connection and the phone may not ring.") {
            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
        }
        if (android.os.Build.VERSION.SDK_INT >= 34) {
            check("Full-screen alerts", nm.canUseFullScreenIntent(),
                "Shows the STOP button and your lost-mode message over the lock screen.") {
                startActivity(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:$packageName")))
            }
        }
        check("Ring through Do Not Disturb (optional)", nm.isNotificationPolicyAccessGranted,
            "The siren already ignores silent mode. This also gets it through Do Not Disturb.") {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
        }
        if (!Locator.locationEnabled(this)) content.addView(text("⚠ Location is switched off in quick settings.", bold = true))

        // options
        content.addView(space())
        content.addView(text("Response", 19f, bold = true))
        content.addView(Switch(this).apply {
            text = "Instant: always connected to Nextcloud"
            textSize = 16f
            isChecked = prefs.instant
            setOnCheckedChangeListener { _, on ->
                prefs.instant = on
                if (on) GuardService.start(this@MainActivity) // when off, the service stops itself after its current wait
                main.postDelayed({ render() }, 500)
            }
        })
        content.addView(text(
            if (prefs.instant) "Rings within a few seconds. Uses a little more battery."
            else "Battery saver: a ring can take up to 15 minutes to arrive.", 14f, muted = true))

        content.addView(space())
        content.addView(button("Test ring (5 seconds)") { GuardService.start(this, GuardService.ACTION_TEST_RING) })
        content.addView(button("Send my location now") {
            GuardService.start(this, GuardService.ACTION_LOCATE_NOW)
            android.widget.Toast.makeText(this, "Sending location…", android.widget.Toast.LENGTH_SHORT).show()
        })

        content.addView(space())
        content.addView(text(
            "If your Nextcloud is only reachable at home, this phone can be found away from home only " +
                "through your VPN (for example WireGuard). In Settings → Network → VPN, set it to “Always-on”.", 14f, muted = true))
        content.addView(space(8))
        content.addView(button("Unpair this phone") { confirmUnpair() })
        aboutSection()
    }

    private fun granted(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    private fun check(label: String, ok: Boolean, why: String, enabled: Boolean = true, fix: () -> Unit) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, (6 * dp).toInt(), 0, (6 * dp).toInt())
        }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(text((if (ok) "✓ " else "✗ ") + label, 16f, bold = !ok))
        if (!ok) col.addView(text(why, 13f, muted = true))
        row.addView(col, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        if (!ok) row.addView(button("Fix") { fix() }.apply { isEnabled = enabled })
        content.addView(row)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        render()
    }

    // ---------------------------------------------------------- pairing

    private fun handlePairIntent(intent: Intent?) {
        val data = intent?.data ?: return
        if (data.scheme != "findmydroid" || data.host != "pair") return
        setIntent(Intent(this, MainActivity::class.java)) // don't re-run on rotation
        confirmPair(data)
    }

    private fun pasteLink() {
        val clip = getSystemService(ClipboardManager::class.java).primaryClip
        val fromClip = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()?.trim()
        val input = EditText(this).apply {
            hint = "findmydroid://pair?…"
            if (fromClip?.startsWith("findmydroid://") == true) setText(fromClip)
        }
        AlertDialog.Builder(this)
            .setTitle("Pairing link")
            .setView(input)
            .setPositiveButton("Pair") { _, _ ->
                val uri = Uri.parse(input.text.toString().trim())
                if (uri.scheme == "findmydroid" && uri.host == "pair") confirmPair(uri) else toast("That is not a Find My Droid pairing link")
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun confirmPair(uri: Uri) {
        val api = uri.getQueryParameter("api") ?: ""
        val token = uri.getQueryParameter("token") ?: ""
        val host = runCatching { Uri.parse(api).host }.getOrNull()
        if (!api.startsWith("https://") || host.isNullOrBlank() || !Regex("^\\d+\\.[A-Za-z0-9]{40}$").matches(token)) {
            toast("This pairing link is not valid")
            return
        }
        val replacing = if (prefs.paired) "\n\nThis replaces the current pairing with ${prefs.serverHost}." else ""
        AlertDialog.Builder(this)
            .setTitle("Pair with $host?")
            .setMessage("$host will be able to see where this phone is and make it ring.$replacing\n\nOnly continue if this is your own Nextcloud.")
            .setPositiveButton("Pair") { _, _ -> pair(api, token) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun pair(api: String, token: String) {
        val wait = AlertDialog.Builder(this).setMessage("Connecting to Nextcloud…").setCancelable(false).show()
        Thread {
            val result = runCatching {
                Api(api, token).hello(
                    JSONObject()
                        .put("model", android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL)
                        .put("appVersion", BuildConfig.VERSION_NAME)
                        .put("instant", prefs.instant)
                )
            }
            main.post {
                wait.dismiss()
                result.onSuccess { state ->
                    GuardService.instance?.stopSelf()
                    prefs.unpair()
                    prefs.api = api
                    prefs.token = token
                    prefs.lastError = null
                    prefs.lastContact = System.currentTimeMillis()
                    prefs.lastLocationSent = 0 // send one right away
                    state.optJSONObject("device")?.let {
                        prefs.deviceName = it.optString("name")
                        prefs.ownerName = it.optString("owner")
                    }
                    App.scheduleHeartbeat(this)
                    GuardService.start(this, GuardService.ACTION_APPLY_STATE, state.toString())
                    toast("Paired as “${prefs.deviceName}”. Now work through the checklist.")
                    render()
                }.onFailure { e ->
                    AlertDialog.Builder(this).setTitle("Pairing failed")
                        .setMessage((e.message ?: e.javaClass.simpleName) + "\n\nCan this phone reach your Nextcloud right now (same network or VPN)?")
                        .setPositiveButton("OK", null).show()
                }
            }
        }.start()
    }

    private fun confirmUnpair() {
        AlertDialog.Builder(this)
            .setTitle("Unpair this phone?")
            .setMessage("Nextcloud will no longer be able to find or ring it. To use it again, make a new pairing code in Nextcloud.")
            .setPositiveButton("Unpair") { _, _ ->
                GuardService.instance?.stopSelf()
                App.cancelHeartbeat(this)
                prefs.unpair()
                render()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun toast(s: String) = android.widget.Toast.makeText(this, s, android.widget.Toast.LENGTH_LONG).show()
}
