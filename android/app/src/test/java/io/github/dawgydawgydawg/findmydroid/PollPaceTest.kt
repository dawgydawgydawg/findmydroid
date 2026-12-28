package io.github.dawgydawgydawg.findmydroid

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PollPaceTest {
    private var clock = 1_797_000_000_000L
    private fun pace() = PollPace { clock }

    /** a call held for its full time and answered half a second later */
    private fun PollPace.fullWait() = answered(waitSeconds * 1000L + 500)

    private fun PollPace.climbTo(level: Int) {
        while (this.level < level) fullWait()
    }

    @Test
    fun startsShortAndGrowsAfterThreeGoodWaits() {
        val p = pace()
        assertEquals(25, p.waitSeconds)
        assertEquals(PollPace.Change.NONE, p.fullWait())
        assertEquals(PollPace.Change.NONE, p.fullWait())
        assertEquals(PollPace.Change.LONGER, p.fullWait())
        assertEquals(50, p.waitSeconds)
        p.climbTo(4)
        assertEquals(280, p.waitSeconds)
        // the top: stays there
        repeat(10) { assertEquals(PollPace.Change.NONE, p.fullWait()) }
        assertEquals(280, p.waitSeconds)
        assertFalse(p.stayAwake)
    }

    @Test
    fun anEarlyAnswerSaysNothing() {
        // a command came, or an older server that never holds longer than 30 s
        val p = pace()
        p.climbTo(1)
        repeat(20) { assertEquals(PollPace.Change.NONE, p.answered(30_300)) }
        assertEquals(50, p.waitSeconds)
    }

    @Test
    fun aCallThatBreaksWhileHeldGoesBackAndThatBecomesTheLimit() {
        val p = pace()
        p.climbTo(2)
        assertEquals(100, p.waitSeconds)
        // a proxy gave up after a minute
        assertEquals(PollPace.Change.SHORTER, p.broke(60_000))
        assertEquals(50, p.waitSeconds)
        repeat(10) { p.fullWait() }
        assertEquals("stays under the wait that failed", 50, p.waitSeconds)
        // half a day later it is tried again
        clock += PollPace.LIMIT_MS + 1
        p.climbTo(2)
        assertEquals(100, p.waitSeconds)
    }

    @Test
    fun aCallThatFailsAtOnceSaysNothingAboutHolding() {
        val p = pace()
        p.climbTo(3)
        assertEquals(PollPace.Change.NONE, p.broke(800)) // no network, server down
        assertEquals(170, p.waitSeconds)
    }

    @Test
    fun aLateAnswerCountsAsTrouble() {
        val p = pace()
        p.climbTo(4)
        // the phone slept through the answer and only an alarm woke it
        assertEquals(PollPace.Change.SHORTER, p.answered(280_000 + 31_000))
        assertEquals(170, p.waitSeconds)
        // a little late is fine
        assertEquals(PollPace.Change.NONE, p.answered(170_000 + 9_000))
        assertEquals(170, p.waitSeconds)
    }

    @Test
    fun troubleAtTheShortestWaitKeepsThePhoneAwakeForAWhile() {
        val p = pace()
        assertEquals(PollPace.Change.NONE, p.broke(45_000))
        assertFalse(p.stayAwake)
        assertEquals(PollPace.Change.STAY_AWAKE, p.answered(25_000 + 30_000))
        assertTrue(p.stayAwake)
        // while awake nothing grows, and more trouble changes nothing
        repeat(10) { assertEquals(PollPace.Change.NONE, p.fullWait()) }
        assertEquals(PollPace.Change.NONE, p.broke(45_000))
        assertEquals(25, p.waitSeconds)
        // afterwards sleeping is tried again
        clock += PollPace.AWAKE_MS + 1
        assertFalse(p.stayAwake)
        p.climbTo(1)
        assertEquals(50, p.waitSeconds)
    }

    @Test
    fun oneBadCallAtTheShortestWaitIsForgivenAfterAGoodOne() {
        val p = pace()
        p.broke(45_000)
        p.fullWait()
        assertEquals(PollPace.Change.NONE, p.broke(45_000))
        assertFalse(p.stayAwake)
    }

    @Test
    fun stayingAwakeLastsLongerEachTimeSleepingFailsAgain() {
        val p = pace()
        p.broke(45_000); p.broke(45_000)
        clock += PollPace.AWAKE_MS + 1
        assertFalse(p.stayAwake)
        p.broke(45_000); p.broke(45_000)
        clock += PollPace.AWAKE_MS + 1
        assertTrue("the second spell is twice as long", p.stayAwake)
        clock += PollPace.AWAKE_MS
        assertFalse(p.stayAwake)
    }

    @Test
    fun anotherNetworkStartsLowerButKeepsWhatWorks() {
        val p = pace()
        p.climbTo(4)
        p.networkChanged()
        assertEquals(50, p.waitSeconds)
        // already low: stays where it is
        val q = pace()
        q.networkChanged()
        assertEquals(25, q.waitSeconds)
    }
}
