package io.github.dawgydawgydawg.findmydroid

/**
 * How long the phone asks Nextcloud to hold a waiting call (long-poll), and whether the phone may sleep meanwhile.
 *
 * A held call costs nothing while nothing happens: the phone sleeps and the answer wakes it. What costs power is
 * every answer and every new call, so the longer a call can be held the better. How long that works depends on
 * what sits between the phone and the server (a reverse proxy that gives up after a minute, a mobile network that
 * forgets a quiet connection), so the wait is found by trying: three calls held for their full time and answered
 * on time lead to the next longer wait; a call that breaks off while it was held, or whose answer comes late,
 * leads back to the wait below, which is then kept as the limit for half a day.
 *
 * If even the shortest wait goes wrong twice, sleeping itself is not working on this phone or network: the phone
 * is then kept awake for a while (as every version before 1.7.0 always did) before it is tried again.
 *
 * No Android here, so it can be tested as it is. [now] is wall-clock milliseconds.
 * Used from the thread that makes the calls and from the one that hears about network changes.
 */
class PollPace(private val now: () -> Long = System::currentTimeMillis) {
    companion object {
        /** seconds; each stays under a time-out that is common somewhere: 60 s and 120 s proxies, 5 min networks */
        val WAITS = intArrayOf(25, 50, 100, 170, 280)
        const val GOOD_TO_STEP_UP = 3
        /** a wait that failed is not tried again for this long */
        const val LIMIT_MS = 12 * 3_600_000L
        /** an answer this much later than the wait asked for came late */
        const val LATE_MS = 15_000L
        /** a call that breaks off sooner than this says nothing about holding a connection */
        const val HELD_MS = 20_000L
        /** kept awake this long after sleeping failed; doubled each time it fails again, up to a day */
        const val AWAKE_MS = 2 * 3_600_000L
        const val AWAKE_MAX_MS = 24 * 3_600_000L
        /** after the network changed, start no higher than this step */
        const val AFTER_NETWORK_CHANGE = 1
    }

    enum class Change { NONE, LONGER, SHORTER, STAY_AWAKE }

    var level = 0
        private set
    private var good = 0
    private var limit = WAITS.lastIndex
    private var limitUntil = 0L
    private var failedAtShortest = 0
    private var awakeUntil = 0L
    private var awakeSpan = AWAKE_MS

    val waitSeconds: Int get() = WAITS[level]

    /** true while the phone is to be kept awake because sleeping between calls went wrong */
    val stayAwake: Boolean @Synchronized get() = now() < awakeUntil

    /** a held call was answered after [ms] */
    @Synchronized
    fun answered(ms: Long): Change {
        val wait = waitSeconds * 1000L
        if (ms > wait + LATE_MS) return trouble()
        // answered early: there was something to do, or an older server that holds for 30 s at most. Says nothing.
        if (ms < wait - 2_000L) return Change.NONE
        good++
        failedAtShortest = 0
        if (stayAwake || good < GOOD_TO_STEP_UP) return Change.NONE
        val top = if (now() < limitUntil) limit else WAITS.lastIndex
        if (level >= top) return Change.NONE
        level++
        good = 0
        if (level >= 2) awakeSpan = AWAKE_MS // sleeping works here after all
        return Change.LONGER
    }

    /** a held call broke off after [ms] on an unchanged network, or had to be cut off because no answer came */
    @Synchronized
    fun broke(ms: Long): Change = if (ms < HELD_MS) Change.NONE else trouble()

    /** another network: what worked on the last one may not work here, so work up again from a short wait */
    @Synchronized
    fun networkChanged() {
        if (level > AFTER_NETWORK_CHANGE) level = AFTER_NETWORK_CHANGE
        good = 0
    }

    private fun trouble(): Change {
        good = 0
        if (stayAwake) return Change.NONE
        if (level > 0) {
            limit = level - 1
            limitUntil = now() + LIMIT_MS
            level = limit
            return Change.SHORTER
        }
        if (++failedAtShortest < 2) return Change.NONE
        failedAtShortest = 0
        awakeUntil = now() + awakeSpan
        awakeSpan = (awakeSpan * 2).coerceAtMost(AWAKE_MAX_MS)
        return Change.STAY_AWAKE
    }
}
