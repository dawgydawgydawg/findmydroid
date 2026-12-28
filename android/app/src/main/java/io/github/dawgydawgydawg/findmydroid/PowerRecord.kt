package io.github.dawgydawgydawg.findmydroid

import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/**
 * What one record of the battery log holds. [col] is the column name in the file and in a shared log;
 * columns are matched by name, so new ones can be added later.
 * Times are in milliseconds, battery charge in microamp hours (uah). Nothing here says where the phone is.
 */
enum class PowerField(val col: String) {
    /** wall-clock time the record starts and ends */
    START("start"), END("end"),
    /** 1 = on the charger, 1 = instant response on; a record ends when either changes */
    CHARGING("charging"), INSTANT("instant"),
    /** time the record covers, and how much of it the phone spent in deep sleep */
    REAL("real_ms"), ASLEEP("asleep_ms"),
    /** screen on and Android's idle mode (Doze); only measured while the guard service runs */
    SCREEN("screen_ms"), DOZE("doze_ms"),
    /** the guard service running, and its wake lock held */
    SERVICE("service_ms"), WAKELOCK("wakelock_ms"),
    /** the whole phone's battery at the start and end: percent, and charge left where the phone reports it */
    LEVEL0("level_start"), LEVEL1("level_end"), UAH0("uah_start"), UAH1("uah_end"),
    /** processor time this app used */
    CPU("cpu_ms"),
    /** calls to Nextcloud: the waiting ones (long-poll) and the time they waited, then the others */
    POLLS("polls"), POLL_MS("poll_ms"), REPORTS("reports"), HELLOS("hellos"), NET_MS("net_ms"),
    NET_FAILS("net_fails"), ON_WIFI("req_wifi"), ON_CELL("req_cell"),
    /** bytes this app sent and received */
    TX("tx_bytes"), RX("rx_bytes"),
    /** fresh location fixes asked for, the time spent waiting for them, and how many found nothing */
    FIXES("fixes"), FIX_MS("fix_ms"), FIX_NONE("fix_none"),
    /** fixes from continuous updates (live sharing, lost mode) and the time those updates ran */
    UPDATES("updates"), UPDATES_MS("updates_ms"),
    RING_MS("ring_ms"),
    /** runs of the 15-minute background check, and starts of the guard service */
    WORKER("worker_runs"), STARTS("service_starts"),
    /**
     * The waiting calls again (from 1.7.0): the seconds they asked Nextcloud to wait, added up; how many were
     * answered late (the phone did not wake for the answer in time); how many broke off while they were held.
     */
    POLL_WAIT("poll_wait_s"), LATE("poll_late"), CUT("poll_cut"),
}

/** One stretch of the battery log: about an hour, all of it either on battery or on the charger. */
class PowerRecord(private val v: LongArray = LongArray(PowerField.entries.size)) {
    operator fun get(f: PowerField) = v[f.ordinal]
    operator fun set(f: PowerField, n: Long) { v[f.ordinal] = n }
    fun add(f: PowerField, n: Long = 1) { v[f.ordinal] += n }
    fun copy() = PowerRecord(v.copyOf())
    fun line(): String = v.joinToString("\t")

    companion object {
        val HEADER: String = PowerField.entries.joinToString("\t") { it.col }

        /** reads a line written under [header]; columns this version doesn't know are skipped, missing ones are 0 */
        fun parse(header: String, line: String): PowerRecord? {
            val names = header.split('\t')
            val parts = line.split('\t')
            if (parts.size != names.size) return null
            val byCol = PowerField.entries.associateBy { it.col }
            val r = PowerRecord()
            for (i in names.indices) {
                val f = byCol[names[i]] ?: continue
                r[f] = parts[i].toLongOrNull() ?: return null
            }
            return r.takeIf { it[PowerField.END] > 0 }
        }
    }
}

/** The records added up, and the handful of figures worth reading. */
class PowerSummary(records: List<PowerRecord>) {
    /** time covered: in all, on battery, on the charger */
    var totalMs = 0L; private set
    var battMs = 0L; private set
    var chargeMs = 0L; private set
    /** on battery only */
    var asleepMs = 0L; private set
    var screenMs = 0L; private set
    var serviceBattMs = 0L; private set
    var levelUsed = 0L; private set
    var uahUsed = 0L; private set
    var uahMs = 0L; private set
    /** what the app did, on battery or not */
    var requests = 0L; private set
    var bytes = 0L; private set
    var onWifi = 0L; private set
    var onCell = 0L; private set
    var fails = 0L; private set
    var fixes = 0L; private set
    var fixMs = 0L; private set
    var cpuMs = 0L; private set
    var wakelockMs = 0L; private set
    var polls = 0L; private set
    var pollMs = 0L; private set
    var late = 0L; private set
    var cut = 0L; private set
    var since = 0L; private set

    init {
        for (r in records) {
            val real = r[PowerField.REAL]
            totalMs += real
            if (since == 0L || r[PowerField.START] < since) since = r[PowerField.START]
            if (r[PowerField.CHARGING] == 0L) {
                battMs += real
                asleepMs += r[PowerField.ASLEEP]
                screenMs += r[PowerField.SCREEN]
                serviceBattMs += r[PowerField.SERVICE]
                levelUsed += r[PowerField.LEVEL0] - r[PowerField.LEVEL1]
                if (r[PowerField.UAH0] > 0 && r[PowerField.UAH1] > 0) {
                    uahUsed += r[PowerField.UAH0] - r[PowerField.UAH1]
                    uahMs += real
                }
            } else {
                chargeMs += real
            }
            requests += r[PowerField.POLLS] + r[PowerField.REPORTS] + r[PowerField.HELLOS]
            bytes += r[PowerField.TX] + r[PowerField.RX]
            onWifi += r[PowerField.ON_WIFI]
            onCell += r[PowerField.ON_CELL]
            fails += r[PowerField.NET_FAILS]
            fixes += r[PowerField.FIXES]
            fixMs += r[PowerField.FIX_MS]
            cpuMs += r[PowerField.CPU]
            wakelockMs += r[PowerField.WAKELOCK]
            polls += r[PowerField.POLLS]
            pollMs += r[PowerField.POLL_MS]
            late += r[PowerField.LATE]
            cut += r[PowerField.CUT]
        }
    }

    private fun perHour(n: Long, ms: Long = totalMs): Double = if (ms <= 0) 0.0 else n * 3_600_000.0 / ms
    private fun share(part: Long, whole: Long): String = if (whole <= 0) "–" else "${(part * 100.0 / whole).toInt().coerceIn(0, 100)} %"
    private fun num(d: Double, digits: Int = 0): String = String.format(Locale.US, "%.${digits}f", d)

    /** name and value, in the order they are shown */
    fun facts(): List<Pair<String, String>> {
        val enough = battMs >= 30 * 60_000L
        val battery = when {
            !enough -> "Not enough time on battery yet"
            else -> num(perHour(levelUsed.coerceAtLeast(0), battMs), 1) + " % per hour" +
                // charge left, where the phone reports it, gives the average current
                (if (uahMs >= 30 * 60_000L && uahUsed > 0) " · ${num(perHour(uahUsed, uahMs) / 1000.0)} mA" else "")
        }
        val bytesPerHour = perHour(bytes)
        val data = if (bytesPerHour >= 1024 * 1024) num(bytesPerHour / 1048576.0, 1) + " MB" else num(bytesPerHour / 1024.0) + " KB"
        return listOf(
            "Logged" to listOfNotNull(
                PowerReport.span(battMs).takeIf { battMs > 0 }?.let { "$it on battery" },
                PowerReport.span(chargeMs).takeIf { chargeMs > 0 }?.let { "$it charging" },
            ).joinToString(" · ").ifEmpty { "Nothing yet" },
            "Battery" to battery,
            "Asleep" to if (battMs > 0) share(asleepMs, battMs) + " of the time on battery" else "–",
            // the screen is only watched while the guard service runs
            "Screen on" to if (battMs > 0 && serviceBattMs >= battMs * 9 / 10) share(screenMs, battMs) + " of the time on battery" else "–",
            "Requests" to if (totalMs <= 0) "–" else num(perHour(requests)) + " per hour · $data per hour" +
                (if (fails > 0) " · $fails failed" else ""),
            "Mobile data" to if (onWifi + onCell > 0) share(onCell, onWifi + onCell) + " of the requests" else "–",
            // how long Nextcloud holds a call before the phone has to ask again; late and broken ones are the cost of long waits
            "Waiting" to if (polls <= 0 || pollMs <= 0) "–" else "${num(pollMs / 1000.0 / polls)} s per call" +
                (if (late > 0) " · $late answered late" else "") + (if (cut > 0) " · $cut broke off" else ""),
            "Location" to if (fixes <= 0) "No fixes asked for" else
                num(perHour(fixes), 1) + " fixes per hour · ${num(fixMs / 1000.0 / fixes)} s each",
            "App CPU" to if (totalMs <= 0) "–" else num(perHour(cpuMs) / 1000.0) + " s per hour",
            "Wake lock" to if (totalMs <= 0) "–" else share(wakelockMs, totalMs) + " of the time",
        )
    }
}

/** The log as text, for sharing. */
object PowerReport {
    const val DAY_MS = 86_400_000L

    fun span(ms: Long): String {
        val min = ms / 60_000
        return when {
            min < 1 -> "under 1 min"
            min < 60 -> "$min min"
            min < 48 * 60 -> "${min / 60} h ${min % 60} min"
            else -> "${min / 1440} d ${(min % 1440) / 60} h"
        }
    }

    fun lastDay(records: List<PowerRecord>, now: Long) = records.filter { it[PowerField.END] > now - DAY_MS }

    private fun time(ms: Long, zone: ZoneId) = Instant.ofEpochMilli(ms).atZone(zone).toLocalDateTime().withNano(0).toString()

    /** [about] is one line on the app and the phone; [records] oldest first */
    fun text(about: String, records: List<PowerRecord>, now: Long, zone: ZoneId): String = buildString {
        append("Find My Droid battery log\n").append(about).append('\n')
        append("Shared ").append(Instant.ofEpochMilli(now).atZone(zone).toOffsetDateTime().withNano(0)).append("\n")
        fun block(title: String, list: List<PowerRecord>) {
            append('\n').append(title).append('\n')
            PowerSummary(list).facts().forEach { (name, value) -> append(name).append(": ").append(value).append('\n') }
        }
        block("LAST 24 HOURS", lastDay(records, now))
        block("WHOLE LOG" + (records.firstOrNull()?.let { ", since " + time(it[PowerField.START], zone) } ?: ""), records)
        append("\nBattery figures are for the whole phone, not only this app.\n")
        append("\nRECORDS (oldest first; start and end in local time; ms = milliseconds, uah = charge left in microamp hours)\n")
        append(PowerRecord.HEADER).append('\n')
        for (r in records) {
            append(time(r[PowerField.START], zone)).append('\t').append(time(r[PowerField.END], zone))
            append(r.line().split('\t').drop(2).joinToString("") { "\t$it" }).append('\n')
        }
    }
}
