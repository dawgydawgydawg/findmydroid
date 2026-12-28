package io.github.dawgydawgydawg.findmydroid

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class PowerRecordTest {
    private val hour = 3_600_000L
    private val t0 = 1_797_000_000_000L // some day in December 2026

    private fun record(start: Long, charging: Boolean = false, fill: PowerRecord.() -> Unit = {}) = PowerRecord().apply {
        this[PowerField.START] = start
        this[PowerField.END] = start + hour
        this[PowerField.CHARGING] = if (charging) 1 else 0
        this[PowerField.INSTANT] = 1
        this[PowerField.REAL] = hour
        fill()
    }

    @Test
    fun aLineReadsBackTheSame() {
        val r = record(t0) { this[PowerField.POLLS] = 144; this[PowerField.UAH0] = 4_100_000; this[PowerField.RX] = 123_456 }
        val back = PowerRecord.parse(PowerRecord.HEADER, r.line())
        assertNotNull(back)
        assertEquals(r.line(), back!!.line())
    }

    @Test
    fun columnsAreMatchedByName() {
        // a file from another version: other order, one column this version doesn't know, most columns missing
        val back = PowerRecord.parse("polls\tfuture_thing\tend\tstart", "7\t99\t2000\t1000")
        assertNotNull(back)
        assertEquals(7, back!![PowerField.POLLS])
        assertEquals(1000, back[PowerField.START])
        assertEquals(2000, back[PowerField.END])
        assertEquals(0, back[PowerField.REPORTS])
    }

    @Test
    fun brokenLinesAreDropped() {
        assertNull(PowerRecord.parse(PowerRecord.HEADER, "1\t2\t3"))
        assertNull(PowerRecord.parse("start\tend", "1000\tx"))
        assertNull(PowerRecord.parse("start\tend", "1000\t0"))
    }

    @Test
    fun theSummaryKeepsBatteryAndChargerApart() {
        val records = listOf(
            // two hours on battery: 4 % and 140 mAh used, asleep for half an hour in all
            record(t0) {
                this[PowerField.LEVEL0] = 80; this[PowerField.LEVEL1] = 78
                this[PowerField.UAH0] = 4_000_000; this[PowerField.UAH1] = 3_930_000
                this[PowerField.ASLEEP] = hour / 2; this[PowerField.SERVICE] = hour; this[PowerField.SCREEN] = hour / 4
                this[PowerField.POLLS] = 140; this[PowerField.REPORTS] = 4; this[PowerField.ON_WIFI] = 108; this[PowerField.ON_CELL] = 36
                this[PowerField.TX] = 100 * 1024; this[PowerField.RX] = 200 * 1024
                this[PowerField.FIXES] = 4; this[PowerField.FIX_MS] = 48_000
                this[PowerField.CPU] = 20_000; this[PowerField.WAKELOCK] = hour
            },
            record(t0 + hour) {
                this[PowerField.LEVEL0] = 78; this[PowerField.LEVEL1] = 76
                this[PowerField.UAH0] = 3_930_000; this[PowerField.UAH1] = 3_860_000
                this[PowerField.SERVICE] = hour; this[PowerField.SCREEN] = hour / 4
                this[PowerField.POLLS] = 140; this[PowerField.REPORTS] = 4; this[PowerField.ON_WIFI] = 144
                this[PowerField.TX] = 100 * 1024; this[PowerField.RX] = 200 * 1024
                this[PowerField.FIXES] = 4; this[PowerField.FIX_MS] = 48_000
                this[PowerField.CPU] = 20_000; this[PowerField.WAKELOCK] = hour
            },
            // one hour on the charger: the level going up must not count as battery used
            record(t0 + 2 * hour, charging = true) {
                this[PowerField.LEVEL0] = 76; this[PowerField.LEVEL1] = 100
                this[PowerField.UAH0] = 3_860_000; this[PowerField.UAH1] = 5_000_000
                this[PowerField.POLLS] = 140; this[PowerField.REPORTS] = 4; this[PowerField.ON_WIFI] = 144
                this[PowerField.TX] = 100 * 1024; this[PowerField.RX] = 200 * 1024
                this[PowerField.FIXES] = 4; this[PowerField.FIX_MS] = 48_000
                this[PowerField.CPU] = 20_000; this[PowerField.WAKELOCK] = hour
            },
        )
        val s = PowerSummary(records)
        assertEquals(2 * hour, s.battMs)
        assertEquals(hour, s.chargeMs)
        assertEquals(4, s.levelUsed)
        assertEquals(140_000, s.uahUsed)
        val facts = s.facts().toMap()
        assertEquals("2 h 0 min on battery · 1 h 0 min charging", facts["Logged"])
        assertEquals("2.0 % per hour · 70 mA", facts["Battery"])
        assertEquals("25 % of the time on battery", facts["Asleep"])
        assertEquals("25 % of the time on battery", facts["Screen on"])
        assertEquals("144 per hour · 300 KB per hour", facts["Requests"])
        assertEquals("8 % of the requests", facts["Mobile data"])
        assertEquals("4.0 fixes per hour · 12 s each", facts["Location"])
        assertEquals("20 s per hour", facts["App CPU"])
        assertEquals("100 % of the time", facts["Wake lock"])
        assertEquals("–", facts["Waiting"]) // no time spent waiting was recorded
    }

    @Test
    fun theSummaryShowsHowLongCallsWaitedAndWhatWentWrong() {
        val calm = record(t0) { this[PowerField.POLLS] = 13; this[PowerField.POLL_MS] = 13 * 270_000L }
        assertEquals("270 s per call", PowerSummary(listOf(calm)).facts().toMap()["Waiting"])
        val rough = record(t0) {
            this[PowerField.POLLS] = 60; this[PowerField.POLL_MS] = 60 * 50_000L
            this[PowerField.LATE] = 2; this[PowerField.CUT] = 1
        }
        assertEquals("50 s per call · 2 answered late · 1 broke off", PowerSummary(listOf(rough)).facts().toMap()["Waiting"])
    }

    @Test
    fun aLogFromBeforeTheNewColumnsStillReads() {
        // 1.6.0 wrote no poll_wait_s, poll_late, poll_cut
        val old = PowerRecord.HEADER.split('\t').dropLast(3)
        val line = old.joinToString("\t") { if (it == "polls") "144" else "5" }
        val back = PowerRecord.parse(old.joinToString("\t"), line)
        assertNotNull(back)
        assertEquals(144, back!![PowerField.POLLS])
        assertEquals(0, back[PowerField.LATE])
        assertEquals(PowerRecord.HEADER.split('\t').size, back.line().split('\t').size)
    }

    @Test
    fun tooLittleTimeOnBatteryGivesNoRate() {
        val facts = PowerSummary(listOf(record(t0, charging = true))).facts().toMap()
        assertEquals("Not enough time on battery yet", facts["Battery"])
        assertEquals("–", facts["Asleep"])
        assertEquals("1 h 0 min charging", facts["Logged"])
        assertEquals("Nothing yet", PowerSummary(emptyList()).facts().toMap()["Logged"])
    }

    @Test
    fun theScreenIsOnlyReportedWhileTheServiceWatchedIt() {
        // battery saver: the guard service was not running, so nobody saw the screen
        val facts = PowerSummary(listOf(record(t0) { this[PowerField.SERVICE] = 60_000 })).facts().toMap()
        assertEquals("–", facts["Screen on"])
    }

    @Test
    fun theSharedTextHoldsTheFiguresAndEveryRecord() {
        val records = listOf(record(t0) { this[PowerField.POLLS] = 144 }, record(t0 + 30 * hour) { this[PowerField.POLLS] = 12 })
        val now = t0 + 31 * hour
        val text = PowerReport.text("App 1.6.0 (11) · Test phone", records, now, ZoneId.of("UTC"))
        assertTrue(text.startsWith("Find My Droid battery log\nApp 1.6.0 (11) · Test phone\n"))
        assertTrue(text.contains("LAST 24 HOURS\nLogged: 1 h 0 min on battery\n"))
        assertTrue(text.contains("WHOLE LOG, since 2026-12-1"))
        assertTrue(text.contains("Logged: 2 h 0 min on battery\n"))
        val table = text.substringAfter(PowerRecord.HEADER + "\n").trim().lines()
        assertEquals(2, table.size)
        val columns = PowerRecord.HEADER.split('\t')
        for (line in table) assertEquals(columns.size, line.split('\t').size)
        assertEquals("144", table[0].split('\t')[columns.indexOf("polls")])
        // only the last day counts for the first block
        assertEquals(1, PowerReport.lastDay(records, now).size)
    }

    @Test
    fun spans() {
        assertEquals("under 1 min", PowerReport.span(59_000))
        assertEquals("42 min", PowerReport.span(42 * 60_000L))
        assertEquals("5 h 20 min", PowerReport.span(5 * hour + 20 * 60_000))
        assertEquals("3 d 4 h", PowerReport.span(76 * hour))
    }
}
