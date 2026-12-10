package io.github.dawgydawgydawg.findmydroid

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.NotificationManager
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.text.SpannableString
import android.text.Spanned
import android.text.format.DateUtils
import android.text.style.ForegroundColorSpan
import android.text.style.UnderlineSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.Window
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import org.json.JSONObject

/** Setup screen: pairing, connection status and history, the permission checklist, and a test ring. */
class MainActivity : Activity() {
    /** Nextcloud's colours: its blue for the header, buttons and links; green / amber / red for status. */
    private object Nc {
        const val BLUE = 0xFF0082C9.toInt()
        const val BLUE_DARK = 0xFF00679E.toInt()
        const val GREEN = 0xFF46BA61.toInt()
        const val AMBER = 0xFFECA700.toInt()
        const val RED = 0xFFE9322D.toInt()
        const val GREY = 0xFF8C8C8C.toInt()
    }

    private lateinit var prefs: Prefs
    private lateinit var content: LinearLayout
    private lateinit var headerSub: TextView
    private var historyBox: ScrollView? = null
    private val main = Handler(Looper.getMainLooper())
    private val dp by lazy { resources.displayMetrics.density }
    private val night by lazy {
        (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    }

    // text colours that stay readable on the light and on the dark background
    private val linkColor get() = if (night) 0xFF5CB4EA.toInt() else Nc.BLUE_DARK
    private val mainText get() = if (night) 0xFFEBEBEB.toInt() else 0xFF222222.toInt() // Nextcloud's body text
    private val okText get() = if (night) Nc.GREEN else 0xFF2D7B41.toInt()
    private val badText get() = if (night) 0xFFFF7A75.toInt() else 0xFFC4231D.toInt()

    private fun px(v: Int) = (v * dp).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestWindowFeature(Window.FEATURE_NO_TITLE) // our own Nextcloud-blue header instead of the action bar
        prefs = Prefs(this)

        // blue header that runs up behind the status bar, like the Nextcloud web header
        headerSub = TextView(this).apply { textSize = 14f; setTextColor(Color.WHITE); alpha = 0.9f }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(Nc.BLUE_DARK, Nc.BLUE))
            addView(TextView(this@MainActivity).apply {
                text = getString(R.string.app_name)
                textSize = 22f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(Color.WHITE)
            })
            addView(headerSub)
        }
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(20), px(16), px(20), px(20))
        }
        val scroll = ScrollView(this).apply {
            clipToPadding = false
            addView(content, MATCH_PARENT, WRAP_CONTENT)
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(header, MATCH_PARENT, WRAP_CONTENT)
            addView(scroll, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        }
        root.setOnApplyWindowInsetsListener { _, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            header.setPadding(px(20) + bars.left, bars.top + px(14), px(20) + bars.right, px(14))
            scroll.setPadding(bars.left, 0, bars.right, bars.bottom)
            WindowInsets.CONSUMED
        }
        setContentView(root)
        window.setDecorFitsSystemWindows(false)
        @Suppress("DEPRECATION") run { // only used before Android 15, which draws behind the bars anyway
            window.statusBarColor = Color.TRANSPARENT
            window.navigationBarColor = Color.TRANSPARENT
        }
        // white status bar icons on the blue header; dark navigation bar icons on the light background
        window.insetsController?.setSystemBarsAppearance(
            if (night) 0 else WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
            WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS)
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
            setTextColor(mainText)
            if (bold) setTypeface(typeface, Typeface.BOLD)
            if (muted) alpha = 0.7f
            setPadding(0, px(4), 0, px(4))
        }

    private fun heading(s: String) = text(s, 19f, bold = true)

    private enum class Look { PRIMARY, DANGER, PLAIN }

    /** Nextcloud-style button: blue for the main actions, red for stopping a ring, plain for the rest. */
    private fun button(label: String, look: Look = Look.PRIMARY, onClick: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        when (look) {
            Look.PRIMARY, Look.DANGER -> {
                val fill = if (look == Look.PRIMARY) Nc.BLUE_DARK else 0xFFC4231D.toInt()
                backgroundTintList = ColorStateList(
                    arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()),
                    intArrayOf(withAlpha(Nc.GREY, 0x55), fill))
                setTextColor(ColorStateList(
                    arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()),
                    intArrayOf(withAlpha(Color.WHITE, 0xAA), Color.WHITE)))
            }
            Look.PLAIN -> Unit
        }
        setOnClickListener { onClick() }
    }

    /** A web link: underlined, in Nextcloud blue, opens the browser. */
    private fun link(label: String, url: String) = TextView(this).apply {
        text = SpannableString(label).apply { setSpan(UnderlineSpan(), 0, label.length, 0) }
        textSize = 16f
        setTextColor(linkColor)
        minHeight = px(48)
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

    private fun withAlpha(color: Int, a: Int) = (color and 0x00FFFFFF) or (a shl 24)

    private fun dot(color: Int, size: Int) = View(this).apply {
        background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color) }
        layoutParams = LinearLayout.LayoutParams(px(size), px(size))
    }

    /** a rounded box tinted with [color], like Nextcloud's notice cards */
    private fun card(color: Int, fill: (LinearLayout) -> Unit): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = GradientDrawable().apply {
            cornerRadius = px(12).toFloat()
            setColor(withAlpha(color, if (night) 0x33 else 0x1F))
            setStroke(px(1), withAlpha(color, 0xAA))
        }
        setPadding(px(16), px(12), px(16), px(12))
        fill(this)
        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(0, px(4), 0, px(8)) }
    }

    /** coloured dot + bold title: the first line of a status card */
    private fun cardTitle(color: Int, title: String) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(dot(color, 14))
        addView(text(title, 18f, bold = true).apply { setPadding(px(10), px(2), 0, px(2)) })
    }

    /** Project and store pages, at the bottom of both screens. */
    private fun aboutSection() {
        content.addView(space())
        content.addView(heading("About"))
        content.addView(text("Find My Droid ${BuildConfig.VERSION_NAME}. Free software (AGPL-3.0).", 14f, muted = true))
        content.addView(link("Project page and help (GitHub)", Links.GITHUB))
        Links.NEXTCLOUD_STORE?.let { content.addView(link("Find My Droid in the Nextcloud app store", it)) }
        Links.FDROID?.let { content.addView(link("Find My Droid on F-Droid", it)) }
    }

    private fun space(h: Int = 16) = View(this).apply { minimumHeight = px(h) }

    private fun render() {
        val historyY = historyBox?.scrollY ?: 0
        historyBox = null
        content.removeAllViews()

        if (!prefs.paired) {
            headerSub.text = "Find and ring this phone from your Nextcloud"
            content.addView(card(Nc.AMBER) { c ->
                c.addView(cardTitle(Nc.AMBER, "Not paired yet"))
                c.addView(text("This app works together with your own Nextcloud server, which needs the Find My Droid app " +
                    "(Nextcloud admin: Apps → search “Find My Droid”). You then find and ring this phone from Nextcloud in a browser.", 15f))
            })
            content.addView(text("To pair: in Nextcloud open Find My Droid → Add phone, then scan the pairing code with the camera (or tap the pairing link on this phone)."))
            content.addView(button("Paste pairing link") { pasteLink() })
            prefs.lastError?.let { content.addView(text(it, muted = true)) }
            aboutSection()
            return
        }

        val server = prefs.serverName
        headerSub.text = if (prefs.deviceName.isNotBlank()) "“${prefs.deviceName}” on $server" else server

        // connection status
        val svc = GuardService.instance
        val contact = when {
            prefs.lastContact <= 0 -> "not yet"
            System.currentTimeMillis() - prefs.lastContact < 60_000 -> "just now"
            else -> DateUtils.getRelativeTimeSpanString(prefs.lastContact).toString()
        }
        val problem = prefs.lastError
        val (color, title, detail) = when {
            problem != null && problem.startsWith("Location") -> Triple(Nc.AMBER, "Connected to $server", "⚠ $problem")
            problem != null -> Triple(Nc.RED, "Not connected", problem)
            prefs.instant && svc?.online == true -> Triple(Nc.GREEN, "Connected to $server", "Nextcloud can ring this phone instantly.")
            prefs.instant -> Triple(Nc.AMBER, "Connecting to $server…", "Opening the always-on connection.")
            else -> Triple(Nc.BLUE, "Battery saver", "Checks in with $server every 15 minutes.")
        }
        content.addView(card(color) { c ->
            c.addView(cardTitle(color, title))
            c.addView(text(detail, 15f))
            if (prefs.ownerName.isNotBlank()) c.addView(text("Owner: ${prefs.ownerName}", 14f, muted = true))
            c.addView(text("Last contact with Nextcloud: $contact", 14f, muted = true))
            Links.nextcloudPage(prefs.api, prefs.token)?.let { url -> c.addView(link("Open this phone in Nextcloud", url)) }
        })
        svc?.let { s ->
            if (s.ringing) content.addView(card(Nc.RED) { c ->
                c.addView(cardTitle(Nc.RED, "Ringing now"))
                c.addView(button("■ Stop ringing", Look.DANGER) {
                    startService(Intent(this, GuardService::class.java).setAction(GuardService.ACTION_STOP_RING))
                })
            })
            if (s.tracking) content.addView(card(Nc.BLUE) { c -> c.addView(cardTitle(Nc.BLUE, "Sharing live location now")) })
        }
        if (prefs.lostMode) content.addView(card(Nc.AMBER) { c ->
            c.addView(cardTitle(Nc.AMBER, "Lost mode is on"))
            c.addView(text("Turn it off from Nextcloud.", 15f))
        })

        // connection and usage history, in its own scrolling box
        content.addView(space(8))
        content.addView(heading("Connection history"))
        content.addView(historyView(historyY))

        // checklist
        content.addView(space())
        content.addView(heading("Setup checklist"))
        val pm = getSystemService(PowerManager::class.java)
        val nm = getSystemService(NotificationManager::class.java)
        check("Notifications", nm.areNotificationsEnabled(),
            "Needed for the stop button and the lost-mode screen.") {
            if (android.os.Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
            else startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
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
        if (!Locator.locationEnabled(this)) content.addView(text("⚠ Location is switched off in quick settings.", bold = true).apply {
            setTextColor(badText)
        })

        // options
        content.addView(space())
        content.addView(heading("Response"))
        content.addView(Switch(this).apply {
            text = "Instant: always connected to Nextcloud"
            textSize = 16f
            setTextColor(mainText)
            isChecked = prefs.instant
            val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
            thumbTintList = ColorStateList(states, intArrayOf(Nc.BLUE, if (night) 0xFFBDBDBD.toInt() else 0xFFFAFAFA.toInt()))
            trackTintList = ColorStateList(states, intArrayOf(withAlpha(Nc.BLUE, 0x80), withAlpha(Nc.GREY, 0x80)))
            setOnCheckedChangeListener { _, on ->
                prefs.instant = on
                History.add(this@MainActivity, History.Kind.INFO,
                    if (on) "Instant mode on: always connected" else "Battery saver on: checking in every 15 min")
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
        content.addView(button("Unpair this phone", Look.PLAIN) { confirmUnpair() }.apply { setTextColor(badText) })
        aboutSection()
    }

    private fun kindColor(k: History.Kind) = when (k) {
        History.Kind.OK -> Nc.GREEN
        History.Kind.INFO -> Nc.GREY
        History.Kind.ACTION -> Nc.BLUE
        History.Kind.WARN -> Nc.AMBER
        History.Kind.ERROR -> Nc.RED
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

    /** newest first, in a fixed-height box that scrolls on its own inside the page */
    private fun historyView(keepY: Int): View {
        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(12), px(8), px(12), px(8))
        }
        val entries = History.read(this).asReversed()
        if (entries.isEmpty()) list.addView(text("Nothing yet. Connections, rings and locations sent will show up here.", 14f, muted = true))
        for (e in entries) {
            val when_ = clock(e.last) + if (e.count > 1) " · ${e.count}× since ${clock(e.first)}" else ""
            list.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, px(5), 0, px(5))
                contentDescription = "${kindName(e.kind)}: ${e.text}, $when_"
                addView(dot(kindColor(e.kind), 10).apply {
                    (layoutParams as LinearLayout.LayoutParams).setMargins(0, px(6), px(10), 0)
                })
                addView(LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(TextView(this@MainActivity).apply { text = e.text; textSize = 14f; setTextColor(mainText) })
                    addView(TextView(this@MainActivity).apply { text = when_; textSize = 12f; setTextColor(mainText); alpha = 0.65f })
                }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            })
        }
        val box = ScrollView(this).apply {
            isNestedScrollingEnabled = true // scrolls by itself; the page scrolls once it hits an end
            isScrollbarFadingEnabled = false
            isVerticalScrollBarEnabled = true
            background = GradientDrawable().apply {
                cornerRadius = px(12).toFloat()
                setColor(withAlpha(Nc.GREY, if (night) 0x26 else 0x12))
                setStroke(px(1), withAlpha(Nc.GREY, 0x66))
            }
            clipToOutline = true
            addView(list, MATCH_PARENT, WRAP_CONTENT)
        }
        historyBox = box
        if (keepY > 0) box.post { box.scrollTo(0, keepY) }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(box, LinearLayout.LayoutParams(MATCH_PARENT, if (entries.size > 3) px(240) else WRAP_CONTENT))
            if (entries.isNotEmpty()) addView(TextView(this@MainActivity).apply {
                text = SpannableString("Clear history").apply { setSpan(UnderlineSpan(), 0, length, 0) }
                textSize = 14f
                setTextColor(linkColor)
                gravity = Gravity.CENTER_VERTICAL or Gravity.END
                minHeight = px(48)
                setOnClickListener { History.clear(this@MainActivity); render() }
            }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
    }

    private fun granted(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    private fun check(label: String, ok: Boolean, why: String, enabled: Boolean = true, fix: () -> Unit) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, px(6), 0, px(6))
        }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val line = SpannableString((if (ok) "✓ " else "✗ ") + label).apply {
            setSpan(ForegroundColorSpan(if (ok) okText else badText), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        col.addView(text(line, 16f, bold = !ok))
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
                    toast("Paired as “${prefs.deviceName}”. Now work through the checklist.")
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
