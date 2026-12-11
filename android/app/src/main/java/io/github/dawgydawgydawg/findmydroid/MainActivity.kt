package io.github.dawgydawgydawg.findmydroid

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.NotificationManager
import android.content.ClipboardManager
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.text.format.DateUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.Window
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import org.json.JSONObject

/** The app's one screen: is this phone findable, what happened lately, and what still needs setting up. */
class MainActivity : Activity() {
    private lateinit var prefs: Prefs
    private lateinit var ui: Ui
    private lateinit var content: LinearLayout
    private lateinit var beacon: BeaconView
    private var historyBox: ScrollView? = null
    private var setupOpen = false
    private var shown: Any? = null // what the screen currently shows; it is rebuilt only when this changes
    private val main = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        prefs = Prefs(this)
        ui = Ui(this)
        beacon = BeaconView(this).apply { setIcon(R.drawable.ic_phone) }

        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply {
            clipToPadding = false
            isVerticalScrollBarEnabled = false
            addView(content, MATCH_PARENT, WRAP_CONTENT)
        }
        // the page scrolls behind the status bar; this strip keeps the clock and icons readable over it
        val statusStrip = View(this).apply { setBackgroundColor(ui.bg) }
        val root = FrameLayout(this).apply {
            setBackgroundColor(ui.bg)
            addView(scroll, MATCH_PARENT, MATCH_PARENT)
            addView(statusStrip, FrameLayout.LayoutParams(MATCH_PARENT, 0, Gravity.TOP))
        }
        root.setOnApplyWindowInsetsListener { _, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            scroll.setPadding(bars.left + ui.px(20), bars.top + ui.px(8), bars.right + ui.px(20), bars.bottom + ui.px(24))
            statusStrip.layoutParams = statusStrip.layoutParams.apply { height = bars.top }
            WindowInsets.CONSUMED
        }
        setContentView(root)
        window.setDecorFitsSystemWindows(false)
        @Suppress("DEPRECATION") run { // only used before Android 15, which draws behind the bars anyway
            window.statusBarColor = Color.TRANSPARENT
            window.navigationBarColor = Color.TRANSPARENT
        }
        val lightBars = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        window.insetsController?.setSystemBarsAppearance(if (ui.night) 0 else lightBars, lightBars)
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

    // ------------------------------------------------------------ state

    private class Check(val icon: Int, val label: String, val ok: Boolean, val why: String, val enabled: Boolean = true, val fix: () -> Unit)

    /** Everything Android has to allow before the phone can be found and rung reliably. */
    private fun checks(): List<Check> {
        val pm = getSystemService(PowerManager::class.java)
        val nm = getSystemService(NotificationManager::class.java)
        val fine = Locator.hasFine(this)
        val list = mutableListOf(
            Check(R.drawable.ic_bell, "Notifications", nm.areNotificationsEnabled(), "For the stop button and the lost-mode screen.") {
                if (android.os.Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
                else startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
            },
            Check(R.drawable.ic_pin, "Location", fine, "Choose “Precise”.") {
                requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), 2)
            },
            Check(R.drawable.ic_locate, "Location: Allow all the time", Locator.hasBackground(this),
                "So the phone can say where it is from a pocket or behind a sofa.", enabled = fine) {
                requestPermissions(arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION), 3)
            },
            Check(R.drawable.ic_battery, "Battery: Unrestricted", pm.isIgnoringBatteryOptimizations(packageName),
                "Otherwise Android pauses the connection and the phone may not ring.") {
                startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
            },
        )
        if (android.os.Build.VERSION.SDK_INT >= 34) {
            list += Check(R.drawable.ic_fullscreen, "Full-screen alerts", nm.canUseFullScreenIntent(),
                "Shows the stop button and your lost-mode message over the lock screen.") {
                startActivity(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:$packageName")))
            }
        }
        list += Check(R.drawable.ic_moon, "Ring through Do Not Disturb", nm.isNotificationPolicyAccessGranted,
            "Optional. The siren already ignores silent mode; this gets it through Do Not Disturb too.") {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
        }
        return list
    }

    private fun contactText(): String = when {
        prefs.lastContact <= 0 -> "No contact yet"
        System.currentTimeMillis() - prefs.lastContact < 60_000 -> "Last contact just now"
        else -> "Last contact " + DateUtils.getRelativeTimeSpanString(prefs.lastContact).toString().replaceFirstChar { it.lowercase() }
    }

    // --------------------------------------------------------------- UI

    private fun add(v: View, top: Int = 0) {
        content.addView(v, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = ui.px(top) })
    }

    private fun openUrl(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: android.content.ActivityNotFoundException) {
            toast("No browser found to open $url")
        }
    }

    /** the mark, a headline and one or two quiet lines under it */
    private fun hero(color: Int, onColor: Int, rings: BeaconView.Rings, title: String, sub: String, meta: String? = null) {
        beacon.color = color
        beacon.onColor = onColor
        beacon.rings = rings
        (beacon.parent as? ViewGroup)?.removeView(beacon)
        content.addView(beacon, LinearLayout.LayoutParams(MATCH_PARENT, ui.px(196)))
        add(ui.label(title, 28f, ui.text, bold = true).apply { gravity = Gravity.CENTER; isAccessibilityHeading = true; setLineSpacing(0f, 1.02f) })
        add(ui.label(sub, 16f, ui.muted).apply { gravity = Gravity.CENTER; setPadding(ui.px(12), 0, ui.px(12), 0) }, 6)
        if (meta != null) add(ui.label(meta, 14f, ui.muted).apply { gravity = Gravity.CENTER; alpha = 0.85f }, 4)
    }

    private fun linkRow(icon: Int, title: String, sub: String?, url: String) = ui.row(icon, title, sub,
        trailing = ui.icon(R.drawable.ic_external, ui.muted, 18)) { openUrl(url) }.apply { contentDescription = "$title, opens in the browser" }

    private fun aboutGroup(): View = ui.group(
        linkRow(R.drawable.ic_help, "Help and source code", null, Links.GITHUB),
        Links.NEXTCLOUD_STORE?.let { linkRow(R.drawable.ic_store, "Nextcloud app store", null, it) },
        Links.FDROID?.let { linkRow(R.drawable.ic_download, "F-Droid", null, it) },
    )

    private fun footer() {
        add(ui.label("Find My Droid ${BuildConfig.VERSION_NAME} · free software, AGPL-3.0", 13f, ui.muted).apply { gravity = Gravity.CENTER; alpha = 0.85f }, 24)
    }

    private fun render() {
        val svc = GuardService.instance
        val checks = if (prefs.paired) checks() else emptyList()
        val history = if (prefs.paired) History.read(this).asReversed() else emptyList()
        val state = listOf(
            prefs.paired, prefs.serverName, prefs.deviceName, prefs.ownerName, prefs.lastError, prefs.instant, prefs.lostMode,
            svc?.online, svc?.ringing, svc?.tracking, contactText(), checks.map { it.ok to it.enabled }, Locator.locationEnabled(this),
            history, setupOpen,
        )
        if (state == shown) return
        shown = state

        val historyY = historyBox?.scrollY ?: 0
        historyBox = null
        content.removeAllViews()
        if (prefs.paired) renderPaired(svc, checks, history, historyY) else renderUnpaired()
    }

    private fun renderUnpaired() {
        hero(ui.accent, ui.onAccent, BeaconView.Rings.STILL, "Find this phone\nfrom your Nextcloud",
            "Ring it, see it on a map or lock it with a message. It talks only to your own server.")

        prefs.lastError?.let { add(ui.banner(R.drawable.ic_alert, ui.badSoft, ui.bad, "Pairing stopped working", it), 12) }

        add(ui.section("Pair this phone"))
        fun step(n: Int, title: String, sub: String? = null) = ui.row(0, title, sub).apply {
            addView(ui.label(n.toString(), 14f, ui.onAccentSoft, bold = true).apply {
                gravity = Gravity.CENTER
                background = ui.rounded(ui.accentSoft, 100)
            }, 0, LinearLayout.LayoutParams(ui.px(28), ui.px(28)).apply { marginEnd = ui.px(14) })
        }
        add(ui.group(
            step(1, "Open Find My Droid in your Nextcloud", "Not there yet? An admin installs it from Apps."),
            step(2, "Choose Add phone"),
            step(3, "Scan the pairing code with this phone’s camera", "Or tap the pairing link, if you are reading it on this phone."),
        ))
        add(ui.button("Paste a pairing link", Ui.Look.TONAL, R.drawable.ic_paste) { pasteLink() }, 16)

        add(ui.section("About"))
        add(aboutGroup())
        footer()
    }

    private fun renderPaired(svc: GuardService?, checks: List<Check>, history: List<History.Entry>, historyY: Int) {
        val server = prefs.serverName
        val problem = prefs.lastError
        val locationProblem = problem?.takeIf { it.startsWith("Location") }

        // --- how things are
        when {
            problem != null && locationProblem == null ->
                hero(ui.bad, if (ui.night) 0xFF3B0A08.toInt() else Color.WHITE, BeaconView.Rings.NONE, "Not connected", problem, contactText())
            prefs.instant && svc?.online == true ->
                hero(ui.accent, ui.onAccent, BeaconView.Rings.PULSE, "Connected", "$server can ring this phone instantly.", contactText())
            prefs.instant ->
                hero(ui.warn, if (ui.night) 0xFF2B1D00.toInt() else Color.WHITE, BeaconView.Rings.STILL, "Connecting…", "Opening the connection to $server.", contactText())
            else ->
                hero(ui.muted, ui.bg, BeaconView.Rings.STILL, "Battery saver", "Checks in with $server every 15 minutes.", contactText())
        }

        // --- what is going on right now
        if (svc?.ringing == true) add(ui.banner(R.drawable.ic_sound, ui.badFill, Color.WHITE, "Ringing now", null,
            ui.button("Stop", Ui.Look.ON_DANGER, R.drawable.ic_stop, small = true) {
                startService(Intent(this, GuardService::class.java).setAction(GuardService.ACTION_STOP_RING))
            }.apply { contentDescription = "Stop ringing" }), 12)
        if (svc?.tracking == true) add(ui.banner(R.drawable.ic_locate, ui.accentSoft, ui.onAccentSoft, "Sharing live location", "Nextcloud asked for it. It stops by itself."), 12)
        if (prefs.lostMode) add(ui.banner(R.drawable.ic_lock, ui.warnSoft, ui.warn, "Lost mode is on", "Turn it off from Nextcloud."), 12)
        if (locationProblem != null) add(ui.banner(R.drawable.ic_alert, ui.warnSoft, ui.warn, "Location is not working", locationProblem), 12)
        if (!Locator.locationEnabled(this)) add(ui.banner(R.drawable.ic_alert, ui.warnSoft, ui.warn, "Location is switched off", "Turn it on in quick settings, or this phone can't say where it is."), 12)

        // --- anything Android still has to allow comes first
        val missing = checks.count { !it.ok }
        if (missing > 0) {
            add(ui.section(if (missing == 1) "1 thing to set up" else "$missing things to set up"))
            add(setupGroup(checks, all = true))
        }

        // --- try it out
        val buttons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        buttons.addView(ui.button("Test ring", Ui.Look.TONAL, R.drawable.ic_sound) { GuardService.start(this, GuardService.ACTION_TEST_RING) }
            .apply { contentDescription = "Test ring, 5 seconds" }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginEnd = ui.px(6) })
        buttons.addView(ui.button("Send location", Ui.Look.TONAL, R.drawable.ic_pin) {
            GuardService.start(this, GuardService.ACTION_LOCATE_NOW)
            toast("Sending location…")
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = ui.px(6) })
        add(buttons, 24)

        val who = listOf(prefs.deviceName.takeIf { it.isNotBlank() }?.let { "“$it”" }, prefs.ownerName.takeIf { it.isNotBlank() }).filterNotNull().joinToString(" · ")
        Links.nextcloudPage(prefs.api, prefs.token)?.let { url ->
            add(ui.group(linkRow(R.drawable.ic_cloud, "Open this phone in Nextcloud", who.ifBlank { null }, url)), 12)
        }

        // --- connection and usage history, in its own scrolling frame
        val clear = if (history.isEmpty()) null else ui.label("Clear", 14f, ui.accent, bold = true).apply {
            setPadding(ui.px(12), ui.px(8), ui.px(4), ui.px(8))
            contentDescription = "Clear activity"
            setOnClickListener { History.clear(this@MainActivity); render() }
        }
        add(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
            addView(ui.section("Activity"), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            if (clear != null) addView(clear)
        })
        add(historyView(history, historyY))

        // --- how fast it answers
        add(ui.section("Response"))
        val toggle = Switch(this).apply {
            isChecked = prefs.instant
            val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
            thumbTintList = ColorStateList(states, intArrayOf(ui.accent, if (ui.night) 0xFFBDBDBD.toInt() else 0xFFFFFFFF.toInt()))
            trackTintList = ColorStateList(states, intArrayOf(ui.alpha(ui.accent, 0x80), ui.alpha(ui.muted, 0x66)))
            isClickable = false // the whole row is the control
            contentDescription = null
        }
        add(ui.group(ui.row(R.drawable.ic_bolt, "Instant",
            if (prefs.instant) "Always connected: rings within seconds. Uses a little more battery."
            else "Off: a ring can take up to 15 minutes to arrive.", toggle) {
            val on = !prefs.instant
            prefs.instant = on
            History.add(this, History.Kind.INFO, if (on) "Instant mode on: always connected" else "Battery saver on: checking in every 15 min")
            if (on) GuardService.start(this) // when off, the service stops itself after its current wait
            main.postDelayed({ render() }, 500)
        }.apply { contentDescription = "Instant response, " + if (prefs.instant) "on" else "off" }))

        if (missing == 0) {
            add(ui.section("Setup"))
            add(setupGroup(checks, all = setupOpen))
        }

        add(ui.section("Good to know"))
        add(ui.group(
            ui.row(R.drawable.ic_shield, "Away from home",
                "If your Nextcloud is only reachable at home, this phone can be found elsewhere only through your VPN, " +
                    "for example WireGuard. Set it to “Always-on” in Settings → Network → VPN."),
            linkRow(R.drawable.ic_help, "Help and source code", null, Links.GITHUB),
            Links.NEXTCLOUD_STORE?.let { linkRow(R.drawable.ic_store, "Nextcloud app store", null, it) },
            Links.FDROID?.let { linkRow(R.drawable.ic_download, "F-Droid", null, it) },
        ))
        add(ui.group(ui.row(R.drawable.ic_leave, "Unpair this phone", null, iconColor = ui.bad, titleColor = ui.bad) { confirmUnpair() }), 12)
        footer()
    }

    /** the permission checklist; when everything is set it folds into one line */
    private fun setupGroup(checks: List<Check>, all: Boolean): View {
        if (!all) return ui.group(ui.row(R.drawable.ic_check, "Everything is set", "${checks.size} of ${checks.size} permissions",
            ui.icon(R.drawable.ic_chevron_down, ui.muted, 20), iconColor = ui.ok) { setupOpen = true; render() })
        return ui.group(*checks.sortedBy { it.ok }.map { c ->
            if (c.ok) ui.row(c.icon, c.label, null, ui.icon(R.drawable.ic_check, ui.ok, 20)).apply { contentDescription = "${c.label}: done" }
            else ui.row(c.icon, c.label, c.why, ui.button("Allow", Ui.Look.TONAL, small = true) { c.fix() }.apply {
                isEnabled = c.enabled
                isClickable = c.enabled
                contentDescription = "Allow: ${c.label}"
            }, iconColor = ui.text)
        }.toTypedArray())
    }

    private fun kindColor(k: History.Kind) = when (k) {
        History.Kind.OK -> ui.ok
        History.Kind.INFO -> ui.muted
        History.Kind.ACTION -> ui.accent
        History.Kind.WARN -> ui.warn
        History.Kind.ERROR -> ui.bad
    }

    private fun kindName(k: History.Kind) = when (k) {
        History.Kind.OK -> "OK"
        History.Kind.INFO -> "Note"
        History.Kind.ACTION -> "Action"
        History.Kind.WARN -> "Warning"
        History.Kind.ERROR -> "Problem"
    }

    private fun clock(t: Long): String = DateUtils.formatDateTime(this, t,
        if (DateUtils.isToday(t)) DateUtils.FORMAT_SHOW_TIME
        else DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH)

    /** the coloured dot of a timeline entry, on a thin rail that joins it to its neighbours */
    private inner class Rail(val color: Int, val first: Boolean, val last: Boolean) : View(this) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun onDraw(canvas: Canvas) {
            val x = width / 2f
            val y = ui.px(19f)
            paint.color = ui.line
            paint.strokeWidth = ui.px(1.5f)
            if (!first) canvas.drawLine(x, 0f, x, y, paint)
            if (!last) canvas.drawLine(x, y, x, height.toFloat(), paint)
            paint.color = ui.surface
            canvas.drawCircle(x, y, ui.px(7f), paint)
            paint.color = color
            canvas.drawCircle(x, y, ui.px(4.5f), paint)
        }
    }

    /** newest first, in a frame of fixed height that scrolls on its own inside the page */
    private fun historyView(entries: List<History.Entry>, keepY: Int): View {
        if (entries.isEmpty()) return ui.group(ui.row(R.drawable.ic_clock, "Nothing yet", "Connections, rings and locations sent will show up here."))
        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.px(8), ui.px(6), ui.px(16), ui.px(6))
        }
        entries.forEachIndexed { i, e ->
            val time = clock(e.last)
            val repeats = if (e.count > 1) "${e.count} times since ${clock(e.first)}" else null
            list.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                contentDescription = "${kindName(e.kind)}: ${e.text}, $time" + (repeats?.let { ", $it" } ?: "")
                addView(Rail(kindColor(e.kind), i == 0, i == entries.lastIndex), LinearLayout.LayoutParams(ui.px(32), MATCH_PARENT))
                addView(LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(0, ui.px(9), 0, ui.px(9))
                    addView(ui.label(e.text, 15f))
                    if (repeats != null) addView(ui.label(repeats, 13f, ui.muted).apply { setPadding(0, ui.px(1), 0, 0) })
                }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                addView(ui.label(time, 13f, ui.muted).apply { setPadding(ui.px(10), ui.px(11), 0, 0) })
            })
        }
        val box = ScrollView(this).apply {
            isNestedScrollingEnabled = true // scrolls by itself; the page scrolls once it hits an end
            isVerticalFadingEdgeEnabled = true
            setFadingEdgeLength(ui.px(28))
            background = ui.rounded(ui.surface, 20)
            clipToOutline = true
            addView(list, MATCH_PARENT, WRAP_CONTENT)
        }
        historyBox = box
        if (keepY > 0) box.post { box.scrollTo(0, keepY) }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(box, LinearLayout.LayoutParams(MATCH_PARENT, if (entries.size > 4) ui.px(236) else WRAP_CONTENT))
        }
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
        val frame = LinearLayout(this).apply {
            setPadding(ui.px(20), ui.px(8), ui.px(20), 0)
            addView(input, MATCH_PARENT, WRAP_CONTENT)
        }
        AlertDialog.Builder(this)
            .setTitle("Pairing link")
            .setView(frame)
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
        if (!api.startsWith("https://") || host.isNullOrBlank() || !Api.TOKEN.matches(token)) {
            toast("This pairing link is not valid")
            return
        }
        val replacing = if (prefs.paired) "\n\nThis replaces the current pairing with ${prefs.serverHost}." else ""
        val dialog = AlertDialog.Builder(this)
            .setTitle("Pair with $host?")
            .setMessage("$host will be able to see where this phone is and make it ring.$replacing\n\nOnly continue if this is your own Nextcloud.")
            .setPositiveButton("Pair") { _, _ -> pair(api, token) }
            .setNegativeButton("Cancel", null)
            .show()
        // ignore taps that pass through another app's overlay (tapjacking)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.filterTouchesWhenObscured = true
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
                    // the pairing code is swapped for a fresh token at once, so a copy of the code is worthless
                    prefs.token = Api.freshToken(state, token) ?: token
                    prefs.lastError = null
                    prefs.lastContact = System.currentTimeMillis()
                    prefs.lastLocationSent = 0 // send one right away
                    state.optJSONObject("device")?.let {
                        prefs.deviceName = it.optString("name")
                        prefs.ownerName = it.optString("owner")
                    }
                    History.add(this, History.Kind.OK, "Paired with ${prefs.serverName} as “${prefs.deviceName}”")
                    App.scheduleHeartbeat(this)
                    GuardService.start(this, GuardService.ACTION_APPLY_STATE, state.toString())
                    toast("Paired as “${prefs.deviceName}”. Now allow what Android asks for.")
                    render()
                }.onFailure { e ->
                    History.add(this, History.Kind.ERROR, "Pairing failed: ${e.message ?: e.javaClass.simpleName}")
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
                History.add(this, History.Kind.INFO, "Unpaired from ${prefs.serverName}")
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
