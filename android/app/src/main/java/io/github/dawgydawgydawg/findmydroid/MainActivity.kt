package io.github.dawgydawgydawg.findmydroid

import android.Manifest
import android.app.Activity
import android.app.Dialog
import android.app.NotificationManager
import android.content.ClipboardManager
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.format.DateFormat
import android.text.format.DateUtils
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.Window
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONObject
import java.util.Date

/**
 * The app's one screen: is this phone findable, what happened lately, and what still needs setting up.
 */
class MainActivity : Activity() {
    private lateinit var prefs: Prefs
    private lateinit var ui: Ui
    private lateinit var root: FrameLayout
    private lateinit var content: LinearLayout
    private lateinit var statusStrip: View
    private var topInset = 0
    private var historyBox: ScrollView? = null
    private var setupOpen = false
    private var shown: Any? = null // what the screen currently shows; it is rebuilt only when this changes
    private var open: Dialog? = null
    private val main = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        prefs = Prefs(this)
        ui = Ui(this)

        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply {
            clipToPadding = false
            isVerticalScrollBarEnabled = false
            addView(content, MATCH_PARENT, WRAP_CONTENT)
        }
        // the page scrolls behind the status bar; this strip keeps the clock and icons readable over it
        statusStrip = View(this)
        root = FrameLayout(this).apply {
            addView(scroll, MATCH_PARENT, MATCH_PARENT)
            addView(statusStrip, FrameLayout.LayoutParams(MATCH_PARENT, 0, Gravity.TOP))
        }
        root.setOnApplyWindowInsetsListener { _, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            scroll.setPadding(bars.left, 0, bars.right, bars.bottom + ui.px(24))
            statusStrip.layoutParams = statusStrip.layoutParams.apply { height = bars.top }
            if (topInset != bars.top) {
                topInset = bars.top
                shown = null
                render()
            }
            WindowInsets.CONSUMED
        }
        setContentView(root)
        window.setDecorFitsSystemWindows(false)
        @Suppress("DEPRECATION") run { // only used before Android 15, which draws behind the bars anyway
            window.statusBarColor = Color.TRANSPARENT
            window.navigationBarColor = Color.TRANSPARENT
        }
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

    override fun onDestroy() {
        open?.dismiss()
        open = null
        super.onDestroy()
    }

    private val ticker = object : Runnable {
        override fun run() { render(); main.postDelayed(this, 5000) }
    }

    // ------------------------------------------------------------ state

    private class Check(val label: String, val ok: Boolean, val why: String, val enabled: Boolean = true, val fix: () -> Unit)

    /** Everything Android has to allow before the phone can be found and rung reliably. */
    private fun checks(): List<Check> {
        val pm = getSystemService(PowerManager::class.java)
        val nm = getSystemService(NotificationManager::class.java)
        val fine = Locator.hasFine(this)
        val list = mutableListOf(
            Check("Notifications", nm.areNotificationsEnabled(), "For the stop button and the lost-mode screen.") {
                if (android.os.Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
                else startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
            },
            Check("Location", fine, "Choose “Precise”.") {
                requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), 2)
            },
            Check("Location: Allow all the time", Locator.hasBackground(this),
                "So the phone can say where it is from a pocket or behind a sofa.", enabled = fine) {
                requestPermissions(arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION), 3)
            },
            Check("Battery: Unrestricted", pm.isIgnoringBatteryOptimizations(packageName),
                "Otherwise Android pauses the connection and the phone may not ring.") {
                startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
            },
        )
        if (android.os.Build.VERSION.SDK_INT >= 34) {
            list += Check("Full-screen alerts", nm.canUseFullScreenIntent(),
                "Shows the stop button and your lost-mode message over the lock screen.") {
                startActivity(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:$packageName")))
            }
        }
        list += Check("Ring through Do Not Disturb", nm.isNotificationPolicyAccessGranted,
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

    /** a time of day the way the phone is set (12 or 24 hours); with the date when it was not today */
    private fun clock(t: Long, withDate: Boolean = true): String {
        if (t <= 0) return "–"
        val time = DateFormat.getTimeFormat(this).format(Date(t))
        return if (!withDate || DateUtils.isToday(t)) time
        else DateUtils.formatDateTime(this, t, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_NO_YEAR) + ", " + time
    }

    private fun span(ms: Long): String {
        val s = (ms / 1000).coerceAtLeast(0)
        return when {
            s < 60 -> "$s s"
            s < 3600 -> "${s / 60} min"
            s < 86_400 -> "${s / 3600} h ${(s % 3600) / 60}"
            else -> "${s / 86_400} d"
        }
    }

    // --------------------------------------------------------------- UI

    private fun add(v: View, top: Int = 0, bleed: Boolean = false) {
        content.addView(v, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
            topMargin = ui.px(top)
            if (!bleed) { marginStart = ui.px(24); marginEnd = ui.px(24) }
        })
    }

    private fun openUrl(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: android.content.ActivityNotFoundException) {
            toast("No browser found to open $url")
        }
    }

    private fun render() {
        val svc = GuardService.instance
        val checks = if (prefs.paired) checks() else emptyList()
        val history = if (prefs.paired) History.read(this).asReversed() else emptyList()
        val down = prefs.paired && prefs.lastError != null
        val state = listOf(
            topInset, prefs.paired, prefs.serverName, prefs.deviceName, prefs.ownerName, prefs.lastError, prefs.instant, prefs.lostMode,
            svc?.online, svc?.ringing, svc?.tracking, checks.map { it.ok to it.enabled }, Locator.locationEnabled(this),
            history, setupOpen, PowerLog.on, PowerLog.hasData(this),
            // the readouts count in minutes, "Next try" in steps of the 5 s tick
            if (prefs.paired) System.currentTimeMillis() / 60_000 else 0,
            if (down) (svc?.nextTryAt ?: 0) / 5000 else 0,
        )
        if (state == shown) return
        shown = state

        val historyY = historyBox?.scrollY ?: 0
        historyBox = null
        content.removeAllViews()
        root.setBackgroundColor(ui.bg)
        if (prefs.paired) renderPaired(svc, checks, history, historyY) else renderUnpaired()
    }

    /** the colour at the top of the page runs up behind the status bar; its icons turn dark or light to match */
    private fun topColour(fill: Int, lightIcons: Boolean) {
        statusStrip.setBackgroundColor(fill)
        val status = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
        val nav = WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        window.insetsController?.setSystemBarsAppearance((if (lightIcons) 0 else status) or (if (ui.night) 0 else nav), status or nav)
    }

    private fun capsLine(left: String, right: String, color: Int) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        addView(ui.cap(left, color).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        if (right.isNotBlank()) addView(ui.cap(right, color).apply { maxLines = 1; setPadding(ui.px(12), 0, 0, 0) })
    }

    private class Readout(val name: String, val value: String)

    /**
     * The top of the paired screen, in ink on the page: who and where, the status picture in a box of its own,
     * the state in one big word, and three figures. Colour lives only in the picture.
     */
    private fun status(link: LinkPicture.State, title: String, sub: String, readouts: List<Readout>) {
        topColour(ui.bg, lightIcons = ui.night)
        add(capsLine("Find My Droid" + (prefs.deviceName.takeIf { it.isNotBlank() }?.let { " / $it" } ?: ""), prefs.ownerName, ui.ink))
        // the page starts under the status bar
        (content.getChildAt(content.childCount - 1).layoutParams as LinearLayout.LayoutParams).topMargin = topInset + ui.px(12)
        add(FrameLayout(this).apply {
            background = ui.shape(Color.TRANSPARENT, 4f, stroke = ui.ink)
            setPadding(ui.px(16), ui.px(14), ui.px(16), ui.px(14))
            addView(LinkPicture(this@MainActivity).apply {
                state = link
                color = when (link) {
                    LinkPicture.State.HOLDS -> ui.up
                    LinkPicture.State.BROKEN -> ui.down
                    LinkPicture.State.WAITING -> ui.muted
                }
                tick = ui.onUp
                contentDescription = when (link) {
                    LinkPicture.State.HOLDS -> "This phone and the server are linked"
                    LinkPicture.State.BROKEN -> "The link between this phone and the server is broken"
                    LinkPicture.State.WAITING -> "Linking this phone and the server"
                }
            }, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }, 16)
        add(ui.oneLine(ui.title(title, 39f), 39f, 22f), 20)
        add(ui.cap(sub, ui.ink).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END }, 12)
        add(View(this).apply { setBackgroundColor(ui.line); minimumHeight = ui.px(1) }, 20)
        add(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            readouts.forEachIndexed { i, r ->
                if (i > 0) addView(View(this@MainActivity).apply { setBackgroundColor(ui.line) }, LinearLayout.LayoutParams(ui.px(1), MATCH_PARENT))
                addView(LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(if (i == 0) 0 else ui.px(12), ui.px(13), ui.px(4), ui.px(16))
                    contentDescription = "${r.name}: ${r.value}"
                    addView(ui.cap(r.name, ui.ink).apply { maxLines = 1 })
                    addView(ui.oneLine(ui.figure(r.value, 20f), 20f, 12f), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = ui.px(8) })
                }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            }
        })
        add(View(this).apply { setBackgroundColor(ui.line); minimumHeight = ui.px(1) })
    }

    /** a section title on its rule, with an optional action at its end */
    private fun head(title: String, action: String? = null, actionLabel: String? = null, top: Int = 28, onAction: (() -> Unit)? = null) {
        val acts = action != null && onAction != null
        add(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
            minimumHeight = ui.px(if (acts) 48 else 0)
            addView(ui.cap(title, ui.ink, strong = true).apply { isAccessibilityHeading = true }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            if (acts) addView(ui.cap(action!!).apply {
                gravity = Gravity.BOTTOM or Gravity.END
                minHeight = ui.px(48)
                minWidth = ui.px(72)
                contentDescription = actionLabel
                setOnClickListener { onAction!!() }
            })
        }, if (acts) maxOf(top - 30, 0) else top)
        add(ui.space(7))
    }

    private fun linkRow(title: String, sub: String?, url: String) =
        ui.row(title, sub, trailing = ui.icon(R.drawable.ic_external, ui.ink, 18)) { openUrl(url) }.apply { contentDescription = "$title, opens in the browser" }

    private fun aboutRows(): Array<View?> = arrayOf(
        linkRow("Help and source code", null, Links.GITHUB),
        Links.NEXTCLOUD_STORE?.let { linkRow("Nextcloud app store", null, it) },
        Links.FDROID?.let { linkRow("F-Droid", null, it) },
    )

    private fun footer() =
        add(ui.cap("Find My Droid ${BuildConfig.VERSION_NAME} · free software, AGPL-3.0").apply { gravity = Gravity.CENTER }, 26)

    private fun renderUnpaired() {
        topColour(ui.blue, lightIcons = true)
        add(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ui.blue)
            setPadding(ui.px(24), topInset + ui.px(12), ui.px(24), ui.px(28))
            addView(capsLine("Find My Droid", "Not paired", Color.WHITE))
            addView(ui.title("Find this phone from Nextcloud", 34f, Color.WHITE), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = ui.px(26) })
            addView(ui.label("Ring it, see it on a map or lock it with a message. It talks only to your own server.", 15.5f, Color.WHITE).apply { setLineSpacing(0f, 1.25f) },
                LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = ui.px(16) })
        }, bleed = true)

        prefs.lastError?.let { add(ui.banner(R.drawable.ic_alert, ui.alarm, "Pairing stopped working", it), 16) }

        head("Pair this phone")
        fun step(n: Int, title: String, sub: String? = null) = ui.row(title, sub).apply {
            addView(ui.figure("0$n", 20f, ui.blue), 0, LinearLayout.LayoutParams(ui.px(42), WRAP_CONTENT).apply { marginEnd = ui.px(4) })
        }
        add(ui.rows(
            step(1, "Open Find My Droid in your Nextcloud", "Not there yet? An admin installs it from Apps."),
            step(2, "Choose Add phone"),
            step(3, "Scan the pairing code with this phone’s camera", "Or tap the pairing link, if you are reading it on this phone."),
        ))
        add(ui.button("Paste a pairing link", Ui.Kind.SECONDARY, R.drawable.ic_paste) { pasteLink() }, 16)

        head("About")
        add(ui.rows(*aboutRows()))
        footer()
    }

    private fun renderPaired(svc: GuardService?, checks: List<Check>, history: List<History.Entry>, historyY: Int) {
        val server = prefs.serverName
        val problem = prefs.lastError
        val locationProblem = problem?.takeIf { it.startsWith("Location") }
        val missing = checks.count { !it.ok }
        val now = System.currentTimeMillis()

        // --- how things are
        val down = problem != null && locationProblem == null
        val up = !down && prefs.instant && svc?.online == true
        val last = Readout("Last contact", clock(prefs.lastContact, withDate = false))
        val since = svc?.upSince ?: 0L
        when {
            down -> status(LinkPicture.State.BROKEN, "No contact", "$problem · retrying", listOf(
                last,
                Readout("Down for", if (prefs.lastContact > 0) span(now - prefs.lastContact) else "–"),
                Readout("Next try", (svc?.nextTryAt ?: 0L).let { if (it > now) span(it - now + 999) else "now" })))
            up -> status(LinkPicture.State.HOLDS, "Connected", server, listOf(
                last, Readout("Up since", if (since > 0) clock(since, withDate = false) else "–"), Readout("Response", "Instant")))
            prefs.instant -> status(LinkPicture.State.WAITING, "Connecting", "Opening the connection to $server", listOf(
                last, Readout("Up since", "–"), Readout("Response", "Instant")))
            else -> status(LinkPicture.State.HOLDS, "Battery saver", "Checks in with $server", listOf(
                last, Readout("Checks every", "15 min"), Readout("Response", "Delayed")))
        }

        // --- what is going on right now
        var first = 16
        fun notice(v: View) { add(v, first); first = 12 }
        if (svc?.ringing == true) notice(ui.banner(R.drawable.ic_sound, ui.blue, "Ringing now", null,
            ui.button("Stop", Ui.Kind.ON_BLOCK, R.drawable.ic_stop, small = true) {
                startService(Intent(this, GuardService::class.java).setAction(GuardService.ACTION_STOP_RING))
            }.apply { contentDescription = "Stop ringing" }))
        if (svc?.tracking == true) notice(ui.banner(R.drawable.ic_locate, ui.blue, "Sharing live location", "Nextcloud asked for it. It stops by itself."))
        if (prefs.lostMode) notice(ui.banner(R.drawable.ic_lock, ui.neutral, "Lost mode is on", "Turn it off from Nextcloud."))
        if (locationProblem != null) notice(ui.banner(R.drawable.ic_alert, ui.alarm, "Location is not working", locationProblem))
        if (!Locator.locationEnabled(this)) notice(ui.banner(R.drawable.ic_alert, ui.alarm, "Location is switched off",
            "Turn it on in quick settings, or this phone can't say where it is."))

        // --- anything Android still has to allow comes first
        if (missing > 0) {
            head(if (missing == 1) "1 thing to set up" else "$missing things to set up", top = 24)
            add(setupRows(checks))
        }

        // --- try it out
        add(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(ui.button("Test ring", Ui.Kind.PRIMARY, R.drawable.ic_sound) { GuardService.start(this@MainActivity, GuardService.ACTION_TEST_RING) }
                .apply { contentDescription = "Test ring, 5 seconds" }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginEnd = ui.px(4) })
            addView(ui.button("Send location", Ui.Kind.SECONDARY, R.drawable.ic_locate) {
                GuardService.start(this@MainActivity, GuardService.ACTION_LOCATE_NOW)
                toast("Sending location…")
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = ui.px(4) })
        }, 16)

        // --- connection and usage history, in its own scrolling frame
        head("Activity", if (history.isEmpty()) null else "Clear", "Clear activity", top = 18) { History.clear(this); render() }
        add(historyView(history, historyY))

        // --- settings
        head("Settings", top = 30)
        val instant = ui.row("Instant response",
            if (prefs.instant) "Always connected: rings within seconds. Uses a little more battery."
            else "Off: a ring can take up to 15 minutes to arrive.", ui.toggle(prefs.instant)) {
            val on = !prefs.instant
            prefs.instant = on
            History.add(this, History.Kind.INFO, if (on) "Instant mode on: always connected" else "Battery saver on: checking in every 15 min")
            if (on) GuardService.start(this)
            // its current call may wait for minutes: end it, so the service stops now (off) or reports the new mode (on)
            GuardService.instance?.modeChanged()
            PowerLog.sample(this) // the battery log keeps the two modes in separate records
            main.postDelayed({ render() }, 500)
        }.apply { contentDescription = "Instant response, " + if (prefs.instant) "on" else "off" }
        val logging = PowerLog.on
        val powerLog = ui.row("Battery log",
            if (logging) "On: notes what the app does and how the battery drains. It stays on this phone."
            else "Off. Turn it on to find out what uses power.", ui.toggle(logging)) {
            PowerLog.enable(this, !logging)
            GuardService.instance?.syncPowerLog()
            render()
        }.apply { contentDescription = "Battery log, " + if (logging) "on" else "off" }
        val powerLogOpen = if (logging || PowerLog.hasData(this)) ui.row("Show the battery log") { showPowerLog() } else null
        val setup: Array<View?> = when {
            missing > 0 -> emptyArray()
            setupOpen -> checks.map { doneRow(it) }.toTypedArray()
            else -> arrayOf(ui.row("Permissions", null, tally(checks)) { setupOpen = true; render() }
                .apply { contentDescription = "Permissions: all ${checks.size} set. Show them." })
        }
        val who = listOf(prefs.deviceName.takeIf { it.isNotBlank() }?.let { "“$it”" }, prefs.ownerName.takeIf { it.isNotBlank() }).filterNotNull().joinToString(" · ")
        add(ui.rows(
            instant,
            powerLog,
            powerLogOpen,
            *setup,
            Links.nextcloudPage(prefs.api, prefs.token)?.let { linkRow("Open this phone in Nextcloud", who.ifBlank { null }, it) },
            ui.row("Away from home",
                "If your Nextcloud is only reachable at home, this phone can be found elsewhere only through your VPN, " +
                    "for example WireGuard. Set it to “Always-on” in Settings → Network → VPN."),
            *aboutRows(),
            ui.row("Unpair this phone", null, color = ui.down) { confirmUnpair() },
        ))
        footer()
    }

    /** the count of permissions: one small block each, then "6/6" */
    private fun tally(checks: List<Check>) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        for (c in checks) addView(View(this@MainActivity).apply { setBackgroundColor(if (c.ok) ui.up else ui.alpha(ui.muted, 0x55)) },
            LinearLayout.LayoutParams(ui.px(7), ui.px(12)).apply { marginEnd = ui.px(3) })
        addView(ui.cap("${checks.count { it.ok }}/${checks.size}", ui.ink).apply { setPadding(ui.px(5), 0, 0, 0) })
    }

    private fun doneRow(c: Check) = ui.row(c.label, null, ui.icon(R.drawable.ic_check, ui.up, 20)).apply { contentDescription = "${c.label}: done" }

    /** the permission checklist while something is still missing: what is missing first, each with its button */
    private fun setupRows(checks: List<Check>): View = ui.rows(*checks.sortedBy { it.ok }.map { c ->
        if (c.ok) doneRow(c)
        else ui.row(c.label, c.why, ui.button("Allow", Ui.Kind.PRIMARY, small = true) { c.fix() }.apply {
            isEnabled = c.enabled
            isClickable = c.enabled
            contentDescription = "Allow: ${c.label}"
        })
    }.toTypedArray())

    // --------------------------------------------------------- activity

    private fun kindName(k: History.Kind) = when (k) {
        History.Kind.OK -> "OK"
        History.Kind.INFO -> "Note"
        History.Kind.ACTION -> "Action"
        History.Kind.WARN -> "Warning"
        History.Kind.ERROR -> "Problem"
    }

    /**
     * The small square at the end of a history line. Green = connected, red = lost or failed,
     * blue = something was done (a ring, a location sent, live location, lost mode, pairing), hollow = a plain note.
     */
    private fun mark(e: History.Entry): View {
        val t = e.text.lowercase()
        val fill = when {
            "lost mode" in t -> if (e.kind == History.Kind.WARN) ui.blue else 0
            e.kind == History.Kind.ERROR || e.kind == History.Kind.WARN -> ui.down
            e.kind == History.Kind.ACTION || "location" in t || "paired with" in t -> ui.blue
            e.kind == History.Kind.OK && "connect" in t -> ui.up
            else -> 0
        }
        return View(this).apply {
            background = if (fill != 0) ui.shape(fill, 0f) else ui.shape(Color.TRANSPARENT, 0f, stroke = ui.muted, strokeDp = 2f)
        }
    }

    /** newest first, in a frame of fixed height that scrolls on its own inside the page */
    private fun historyView(entries: List<History.Entry>, keepY: Int): View {
        if (entries.isEmpty()) return ui.rows(ui.row("Nothing yet", "Connections, rings and locations sent will show up here."))
        val views = entries.map { e ->
            val repeats = if (e.count > 1) ", ${e.count} times since ${clock(e.first)}" else ""
            LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                contentDescription = "${kindName(e.kind)}: ${e.text}, ${clock(e.last)}$repeats"
                minimumHeight = ui.px(44)
                setPadding(0, ui.px(9), 0, ui.px(9))
                addView(TextView(this@MainActivity).apply {
                    text = if (DateUtils.isToday(e.last)) clock(e.last) else
                        DateUtils.formatDateTime(this@MainActivity, e.last, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_NO_YEAR) + "\n" + clock(e.last, withDate = false)
                    typeface = ui.mono
                    textSize = 11.5f
                    isAllCaps = true
                    setTextColor(ui.muted)
                }, LinearLayout.LayoutParams(ui.px(58), WRAP_CONTENT))
                val line = SpannableStringBuilder(e.text)
                if (e.count > 1) {
                    line.append(" · ${e.count}×")
                    line.setSpan(ForegroundColorSpan(ui.muted), e.text.length, line.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                addView(ui.label(line, 14f, ui.ink, bold = true), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                addView(mark(e), LinearLayout.LayoutParams(ui.px(10), ui.px(10)).apply { marginStart = ui.px(12) })
            }
        }
        val list = ui.rows(*views.toTypedArray())
        if (entries.size <= 5) return list
        val box = ScrollView(this).apply {
            isNestedScrollingEnabled = true // scrolls by itself; the page scrolls once it hits an end
            isVerticalFadingEdgeEnabled = true
            setFadingEdgeLength(ui.px(28))
            isVerticalScrollBarEnabled = false
            addView(list, MATCH_PARENT, WRAP_CONTENT)
        }
        historyBox = box
        if (keepY > 0) box.post { box.scrollTo(0, keepY) }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(box, LinearLayout.LayoutParams(MATCH_PARENT, ui.px(246)))
        }
    }

    // ------------------------------------------------------ battery log

    /** the figures of the last 24 hours, and a way to hand the whole log to someone who can read it */
    private fun showPowerLog() {
        PowerLog.sample(this)
        val now = System.currentTimeMillis()
        val all = PowerLog.records(this)
        val day = PowerSummary(PowerReport.lastDay(all, now))
        val sheet = ui.sheet("Battery log", when {
            day.totalMs < 60_000 -> "Nothing logged yet"
            day.totalMs >= PowerReport.DAY_MS - 30 * 60_000 -> "Last 24 hours"
            else -> "Last " + PowerReport.span(day.totalMs)
        })
        if (day.totalMs >= 60_000) sheet.add(ui.facts(*day.facts().map { it.first to it.second as CharSequence }.toTypedArray()))
        sheet.add(ui.note((if (PowerLog.on) "" else "The log is switched off; this is what it held. ") +
            "The battery figures are for the whole phone, not only this app. The log holds no locations and stays on this phone unless you share it."), 16)
        sheet.add(ui.buttonRow(
            ui.button("Clear", Ui.Kind.SECONDARY) {
                PowerLog.clear(this)
                sheet.dismiss()
                render()
            }.apply { contentDescription = "Clear the battery log" },
            ui.button("Share the log", Ui.Kind.GO) {
                sheet.dismiss()
                val about = "App ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}" +
                    " · Android ${android.os.Build.VERSION.RELEASE} · instant response ${if (prefs.instant) "on" else "off"}"
                val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_SUBJECT, "Find My Droid battery log")
                    .putExtra(Intent.EXTRA_TEXT, PowerReport.text(about, all, now, java.time.ZoneId.systemDefault()))
                runCatching { startActivity(Intent.createChooser(send, null)) }.onFailure { toast("No app found to share the log with") }
            },
        ), 20)
        show(sheet)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        render()
    }

    // ---------------------------------------------------------- pairing

    private fun show(sheet: Ui.Sheet): Ui.Sheet {
        open?.dismiss()
        open = sheet.dialog
        sheet.dialog.setOnDismissListener { if (open === sheet.dialog) open = null }
        sheet.show()
        return sheet
    }

    private fun handlePairIntent(intent: Intent?) {
        val data = intent?.data ?: return
        if (data.scheme != "findmydroid" || data.host != "pair") return
        setIntent(Intent(this, MainActivity::class.java)) // don't re-run on rotation
        confirmPair(data)
    }

    private fun pasteLink() {
        val clip = getSystemService(ClipboardManager::class.java).primaryClip
        val fromClip = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()?.trim()
        val sheet = ui.sheet("Pairing link", "Paste a pairing link")
        val input = EditText(this).apply {
            hint = "findmydroid://pair?…"
            if (fromClip?.startsWith("findmydroid://") == true) setText(fromClip)
            textSize = 14f
            typeface = ui.mono
            setTextColor(ui.ink)
            setHintTextColor(ui.muted)
            maxLines = 4
            minHeight = ui.px(56)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
            background = ui.shape(Color.TRANSPARENT, 4f, stroke = ui.ink)
            setPadding(ui.px(16), ui.px(14), ui.px(16), ui.px(14))
            contentDescription = "Pairing link"
        }
        sheet.add(input)
        sheet.add(ui.note("It starts with findmydroid:// and comes from “Add phone” in your Nextcloud."), 14)
        sheet.add(ui.buttonRow(
            ui.button("Cancel", Ui.Kind.SECONDARY) { sheet.dismiss() },
            ui.button("Continue", Ui.Kind.GO) {
                val uri = Uri.parse(input.text.toString().trim())
                sheet.dismiss()
                if (uri.scheme == "findmydroid" && uri.host == "pair") confirmPair(uri) else toast("That is not a Find My Droid pairing link")
            },
        ), 20)
        show(sheet)
    }

    private fun confirmPair(uri: Uri) {
        val api = uri.getQueryParameter("api") ?: ""
        val token = uri.getQueryParameter("token") ?: ""
        val host = runCatching { Uri.parse(api).host }.getOrNull()
        if (!api.startsWith("https://") || host.isNullOrBlank() || !Api.TOKEN.matches(token)) {
            toast("This pairing link is not valid")
            return
        }
        val sheet = ui.sheet("Pairing request", "Pair this phone?")
        val facts = mutableListOf<Pair<String, CharSequence>>(
            "Server" to host,
            "This phone" to (android.os.Build.MANUFACTURER.replaceFirstChar { it.uppercase() } + " " + android.os.Build.MODEL),
        )
        if (prefs.paired) facts += "Replaces" to "the pairing with ${prefs.serverHost}"
        sheet.add(ui.facts(*facts.toTypedArray()))
        sheet.add(ui.note("$host will be able to see where this phone is, make it ring and lock it with a message. " +
            "Only continue if this is your own Nextcloud. You can unpair at any time."), 16)
        val pair = ui.button("Pair", Ui.Kind.GO, R.drawable.ic_check) {
            sheet.dismiss()
            pair(api, token)
        }
        // ignore taps that pass through another app's overlay (tapjacking)
        pair.filterTouchesWhenObscured = true
        sheet.add(ui.buttonRow(ui.button("Cancel", Ui.Kind.SECONDARY) { sheet.dismiss() }, pair), 20)
        show(sheet)
    }

    private fun pair(api: String, token: String) {
        val wait = ui.sheet("Pairing", "Connecting to Nextcloud…", cancelable = false)
        wait.add(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(ProgressBar(this@MainActivity).apply { indeterminateTintList = ColorStateList.valueOf(ui.blue) },
                LinearLayout.LayoutParams(ui.px(28), ui.px(28)).apply { marginEnd = ui.px(14) })
            addView(ui.note("Asking ${runCatching { Uri.parse(api).host }.getOrNull() ?: "the server"} to pair this phone."))
        })
        show(wait)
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
                    if (isFinishing || isDestroyed) return@onFailure
                    val failed = ui.sheet("Pairing", "Pairing failed")
                    failed.add(ui.note((e.message ?: e.javaClass.simpleName) + "\n\nCan this phone reach your Nextcloud right now (same network or VPN)?"))
                    failed.add(ui.button("OK", Ui.Kind.PRIMARY) { failed.dismiss() }, 20)
                    show(failed)
                }
            }
        }.start()
    }

    private fun confirmUnpair() {
        val sheet = ui.sheet("Pairing", "Unpair this phone?")
        if (prefs.serverName.isNotBlank()) sheet.add(ui.facts("Server" to prefs.serverName, "This phone" to prefs.deviceName.ifBlank { "–" }))
        sheet.add(ui.note("Nextcloud will no longer be able to find or ring it. To use it again, make a new pairing code in Nextcloud."), 16)
        sheet.add(ui.buttonRow(
            ui.button("Cancel", Ui.Kind.SECONDARY) { sheet.dismiss() },
            ui.button("Unpair", Ui.Kind.DANGER, R.drawable.ic_leave) {
                sheet.dismiss()
                History.add(this, History.Kind.INFO, "Unpaired from ${prefs.serverName}")
                GuardService.instance?.stopSelf()
                App.cancelHeartbeat(this)
                prefs.unpair()
                render()
            },
        ), 20)
        show(sheet)
    }

    private fun toast(s: String) = android.widget.Toast.makeText(this, s, android.widget.Toast.LENGTH_LONG).show()
}
