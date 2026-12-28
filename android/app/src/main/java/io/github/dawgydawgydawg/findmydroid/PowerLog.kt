package io.github.dawgydawgydawg.findmydroid

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.TrafficStats
import android.os.BatteryManager
import android.os.Process
import android.os.SystemClock
import android.provider.Settings
import java.io.File

/**
 * The battery log: what the app did (calls to Nextcloud, location fixes, processor time, wake lock) next to
 * what the phone's battery did meanwhile (charge used, time in deep sleep). It is there to find out what costs power.
 *
 * Off unless switched on in Settings; while off nothing is counted and nothing is written.
 * Kept on the phone only (app-private files, excluded from backups), about two weeks at most.
 * It leaves the phone only when the user shares it. No locations and no server name are stored.
 *
 * It adds no wake-ups of its own: the guard service samples at most once a minute, when it is awake anyway
 * (its tick, and each time a call to Nextcloud comes back); the 15-minute check samples when it runs anyway.
 */
@SuppressLint("StaticFieldLeak") // the only context kept is the application itself
object PowerLog {
    /** things that are on for a while; the time each was on is added to its field */
    enum class S(val field: PowerField) {
        SCREEN(PowerField.SCREEN), DOZE(PowerField.DOZE), SERVICE(PowerField.SERVICE),
        WAKELOCK(PowerField.WAKELOCK), UPDATES(PowerField.UPDATES_MS), RING(PowerField.RING_MS),
    }

    private const val FILE = "power.tsv"    // finished records, oldest first, under a header line
    private const val CURRENT = "power.cur" // the record being filled, and where the phone's counters stood
    private const val MAX = 400
    private const val SAMPLE_MS = 60_000L
    private const val SAVE_MS = 5 * 60_000L
    private const val RECORD_MS = 3_600_000L
    /** a record younger than this changes sides when the charger does, instead of ending */
    private const val SETTLE_MS = 60_000L

    @Volatile var on = false
        private set

    /** the application itself, never an activity or a service, so holding on to it leaks nothing */
    private var app: Context? = null
    private var cur: PowerRecord? = null
    private val since = LongArray(S.entries.size) // elapsedRealtime from which a state is still to be counted, 0 = off
    // where the phone's own counters stood at the last sample
    private var boot = 0
    private var lastReal = 0L
    private var lastUp = 0L
    private var lastTx = -1L
    private var lastRx = -1L
    private var lastCpu = 0L
    @Volatile private var lastSample = 0L
    private var lastSave = 0L

    /** once per process, when the app starts */
    @Synchronized
    fun init(ctx: Context) {
        app = ctx.applicationContext
        on = Prefs(ctx).powerLog
        if (!on) return
        restore(ctx)
        sample(ctx)
    }

    @Synchronized
    fun enable(ctx: Context, enabled: Boolean) {
        if (enabled == on) return
        if (enabled) {
            Prefs(ctx).powerLog = true
            cur = null
            lastReal = 0
            since.fill(0)
            lastCpu = Process.getElapsedCpuTime()
            on = true
            sample(ctx, save = true)
        } else {
            sample(ctx)
            cur?.let { finish(ctx, it) }
            cur = null
            File(ctx.filesDir, CURRENT).delete()
            on = false
            Prefs(ctx).powerLog = false
        }
    }

    fun add(f: PowerField, n: Long = 1) {
        if (!on) return
        synchronized(this) { cur?.add(f, n) }
    }

    /** one call to Nextcloud ended; [path] is "poll…", "report" or "hello" */
    fun request(path: String, ms: Long, ok: Boolean) {
        if (!on) return
        val mobile = app?.let { onMobileData(it) }
        synchronized(this) {
            val r = cur ?: return
            when {
                path.startsWith("poll") -> { r.add(PowerField.POLLS); r.add(PowerField.POLL_MS, ms) }
                path.startsWith("hello") -> { r.add(PowerField.HELLOS); r.add(PowerField.NET_MS, ms) }
                else -> { r.add(PowerField.REPORTS); r.add(PowerField.NET_MS, ms) }
            }
            if (!ok) r.add(PowerField.NET_FAILS)
            if (mobile != null) r.add(if (mobile) PowerField.ON_CELL else PowerField.ON_WIFI)
        }
    }

    /** a fresh location fix was asked for and took [ms] */
    fun fix(ms: Long, found: Boolean) {
        if (!on) return
        synchronized(this) {
            val r = cur ?: return
            r.add(PowerField.FIXES)
            r.add(PowerField.FIX_MS, ms)
            if (!found) r.add(PowerField.FIX_NONE)
        }
    }

    fun state(s: S, active: Boolean) {
        if (!on) return
        synchronized(this) {
            val now = SystemClock.elapsedRealtime()
            val from = since[s.ordinal]
            if (from != 0L) cur?.add(s.field, now - from)
            since[s.ordinal] = if (active) now else 0L
        }
    }

    /** the guard service calls this from its 5-second tick and whenever a call to Nextcloud comes back */
    fun tick(ctx: Context) {
        if (on && SystemClock.elapsedRealtime() - lastSample >= SAMPLE_MS) sample(ctx)
    }

    /**
     * Brings the current record up to now: time covered, deep sleep, battery, processor time, bytes.
     * Starts a new record after about an hour, or when the charger or the response mode changed.
     * [onCharger] is given when Android has just said so: its battery report lags a moment behind that news.
     */
    @Synchronized
    fun sample(ctx: Context, save: Boolean = false, onCharger: Boolean? = null) {
        if (!on) return
        val wall = System.currentTimeMillis()
        val real = SystemClock.elapsedRealtime()
        val up = SystemClock.uptimeMillis()
        val (level, charging) = Locator.battery(ctx)
        val uah = runCatching {
            ctx.getSystemService(BatteryManager::class.java).getLongProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
        }.getOrDefault(0L).coerceAtLeast(0L)
        val instant = if (Prefs(ctx).instant) 1L else 0L
        val plugged = if (onCharger ?: (charging == true)) 1L else 0L
        val bootNow = runCatching { Settings.Global.getInt(ctx.contentResolver, Settings.Global.BOOT_COUNT, 0) }.getOrDefault(0)
        val cpu = Process.getElapsedCpuTime()
        val tx = TrafficStats.getUidTxBytes(Process.myUid())
        val rx = TrafficStats.getUidRxBytes(Process.myUid())

        var r = cur
        var changed = save
        // the phone's clocks and byte counts start again after a reboot: what was counted before it stands as it is
        if (r != null && (lastReal <= 0 || bootNow != boot || real < lastReal)) {
            finish(ctx, r)
            r = null
        }
        if (r != null) {
            r.add(PowerField.REAL, real - lastReal)
            r.add(PowerField.ASLEEP, ((real - lastReal) - (up - lastUp)).coerceAtLeast(0))
            for (s in S.entries) {
                val from = since[s.ordinal]
                if (from != 0L) { r.add(s.field, (real - from).coerceAtLeast(0)); since[s.ordinal] = real }
            }
            // a smaller figure than last time means a new process: all of it is new
            r.add(PowerField.CPU, if (cpu >= lastCpu) cpu - lastCpu else cpu)
            if (tx >= 0 && lastTx in 0..tx) r.add(PowerField.TX, tx - lastTx)
            if (rx >= 0 && lastRx in 0..rx) r.add(PowerField.RX, rx - lastRx)
            r[PowerField.END] = wall
            if (level != null) r[PowerField.LEVEL1] = level.toLong()
            r[PowerField.UAH1] = uah
            // a charger that keeps cutting in and out (a loose cable, a wireless pad) would make a record every
            // two seconds and push the real ones out of the log: a record that has only just begun is relabelled instead
            if (r[PowerField.CHARGING] != plugged && r[PowerField.REAL] < SETTLE_MS) r[PowerField.CHARGING] = plugged
            if (r[PowerField.CHARGING] != plugged || r[PowerField.INSTANT] != instant || r[PowerField.REAL] >= RECORD_MS) {
                finish(ctx, r)
                r = null
            }
        }
        if (r == null) {
            r = PowerRecord()
            r[PowerField.START] = wall
            r[PowerField.END] = wall
            r[PowerField.CHARGING] = plugged
            r[PowerField.INSTANT] = instant
            r[PowerField.LEVEL0] = (level ?: 0).toLong()
            r[PowerField.LEVEL1] = (level ?: 0).toLong()
            r[PowerField.UAH0] = uah
            r[PowerField.UAH1] = uah
            for (s in S.entries) if (since[s.ordinal] != 0L) since[s.ordinal] = real
            changed = true
        }
        cur = r
        boot = bootNow
        lastReal = real
        lastUp = up
        lastCpu = cpu
        lastTx = tx
        lastRx = rx
        lastSample = real
        if (changed || real - lastSave >= SAVE_MS) {
            lastSave = real
            write(File(ctx.filesDir, CURRENT), "${PowerRecord.HEADER}\n$boot\t$lastReal\t$lastUp\t$lastTx\t$lastRx\n${r.line()}\n")
        }
    }

    /** everything logged, oldest first, with the record being filled last */
    @Synchronized
    fun records(ctx: Context): List<PowerRecord> = finished(ctx) + listOfNotNull(cur?.copy()?.takeIf { it[PowerField.REAL] > 0 })

    @Synchronized
    fun hasData(ctx: Context) = cur != null || File(ctx.filesDir, FILE).exists()

    @Synchronized
    fun clear(ctx: Context) {
        File(ctx.filesDir, FILE).delete()
        File(ctx.filesDir, CURRENT).delete()
        cur = null
        lastReal = 0
        if (on) sample(ctx, save = true)
    }

    // -------------------------------------------------------------- files

    private fun finished(ctx: Context): List<PowerRecord> {
        val f = File(ctx.filesDir, FILE)
        if (!f.exists()) return emptyList()
        return runCatching {
            val lines = f.readLines()
            val header = lines.firstOrNull() ?: return emptyList()
            lines.drop(1).mapNotNull { PowerRecord.parse(header, it) }
        }.getOrDefault(emptyList())
    }

    /** moves a record to the finished ones; records of under a second are dropped */
    private fun finish(ctx: Context, r: PowerRecord) {
        if (r[PowerField.REAL] < 1000) return
        val keep = (finished(ctx) + r).takeLast(MAX)
        write(File(ctx.filesDir, FILE), PowerRecord.HEADER + "\n" + keep.joinToString("") { it.line() + "\n" })
    }

    private fun write(f: File, text: String) {
        runCatching {
            val tmp = File(f.parentFile, f.name + ".tmp")
            tmp.writeText(text)
            tmp.renameTo(f)
        }
    }

    /** picks up the record a previous process was filling */
    private fun restore(ctx: Context) {
        val lines = runCatching { File(ctx.filesDir, CURRENT).readLines() }.getOrNull() ?: return
        if (lines.size < 3) return
        val base = lines[1].split('\t').map { it.toLongOrNull() ?: return }
        if (base.size < 5) return
        cur = PowerRecord.parse(lines[0], lines[2]) ?: return
        boot = base[0].toInt()
        lastReal = base[1]
        lastUp = base[2]
        lastTx = base[3]
        lastRx = base[4]
        lastCpu = 0 // a new process: its processor time counts from zero
    }

    /** true on mobile data, false on Wi-Fi or cable, null when there is no network; a VPN counts as what carries it */
    private fun onMobileData(ctx: Context): Boolean? = runCatching {
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return null
        when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> true
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> false
            else -> null
        }
    }.getOrNull()
}
