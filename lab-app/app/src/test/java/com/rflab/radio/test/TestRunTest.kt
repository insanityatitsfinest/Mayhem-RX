package com.rflab.radio.test

import com.rflab.radio.core.*
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import org.junit.Assert.*
import org.junit.Test

class TestRunTest {
    private val clock = AtomicLong(1_000_000)
    private val config = RadioConfig(100_000_000)
    private val second = config.rateHz * 2

    /** A radio the test drives: what is put in [todo] runs on the radio's own thread. */
    private class FakeIq : IqRadio {
        val todo = LinkedBlockingQueue<(IqListener) -> End?>()
        @Volatile var stopped = false
        override fun run(config: RadioConfig, listener: IqListener): End {
            listener.onStart(BoardInfo("HackRF One", "0000", "v1"), config)
            while (true) todo.take()(listener)?.let { return it }
        }
        override fun stop() { stopped = true; todo.add { End.Stopped } }
    }

    private class FakeBoard : ListeningBoard {
        val todo = LinkedBlockingQueue<(BoardListener) -> End?>()
        override fun run(listener: BoardListener): End { while (true) todo.take()(listener)?.let { return it } }
        override fun stop() { todo.add { End.Stopped } }
    }

    private class FakeRecorder : IqRecorder {
        val starts = AtomicInteger(); val ends = AtomicInteger()
        @Volatile var closed = false
        @Volatile override var problem: String? = null
        override val droppedBytes = 0L
        override val writtenBytes = 0L
        override fun onStart(board: BoardInfo, config: RadioConfig) { starts.incrementAndGet() }
        override fun onIq(data: ByteArray, len: Int, nanos: Long) {}
        override fun onLosses(times: Int, longestSamples: Long) {}
        override fun onEnd(early: Boolean) { ends.incrementAndGet() }
        override fun onFix(fix: Fix) {}
        override fun close() { closed = true }
    }

    private val recorder = FakeRecorder()
    private val radios = LinkedBlockingQueue<Door<IqRadio>>()
    private val boards = LinkedBlockingQueue<Door<ListeningBoard>>()
    @Volatile private var screenOn = false

    private fun run(kind: TestKind) = TestRun(
        kind, Journal("x", kind.id, 0, "p", "a", "v"), config,
        { radios.poll() ?: Door.Shut("Not there.") }, { boards.poll() ?: Door.Shut("Not there.") },
        recorder, { Phone(screenOn, 80, false, 30.0, 0) }, clock::get, retryMs = 5,
    )

    private fun until(what: () -> Boolean) {
        val end = System.nanoTime() + 5_000_000_000
        while (!what()) { assertTrue("waited too long", System.nanoTime() < end); Thread.sleep(2) }
    }
    private fun FakeIq.send(seconds: Double) { todo.add { it.onIq(ByteArray((second * seconds).toInt()), (second * seconds).toInt(), 0); null } }
    private fun FakeIq.losses(n: Int, longest: Long = 0) { todo.add { it.onLosses(n, longest); null } }
    private fun FakeIq.settle() { until { todo.isEmpty() }; Thread.sleep(20) }

    @Test fun aCleanTestAPasses() {
        val hw = FakeIq(); radios.add(Door.Open(hw)); screenOn = true
        val t = run(TestKind.A); t.start()
        hw.losses(0); hw.send(0.5); hw.settle()
        assertTrue(t.beat())
        var going = true
        var s = 0
        while (going) { hw.send(1.0); hw.settle(); clock.addAndGet(1000); going = t.beat(); s++; assertTrue(s <= 600) }
        val j = t.finish()
        assertEquals(600, s)
        assertEquals(Ended.DONE, j.ended)
        assertEquals(0, j.lostTimes)
        assertTrue(j.hackrfOn && hw.stopped && recorder.closed)
        assertEquals(1000, j.arrivedPerMille)
        assertEquals(Verdict(Result.PASS, emptyList()), judge(j))
    }

    @Test fun aRadioThatDropsOffIsOpenedAgainAndCounted() {
        val one = FakeIq(); val two = FakeIq(); radios.add(Door.Open(one))
        val t = run(TestKind.B); t.start()
        one.losses(0); one.send(1.0); one.losses(2, 20_000); one.settle(); t.beat()
        one.todo.add { End.Gone("The HackRF was unplugged.") }
        until { !t.snapshot().hackrfOn }
        clock.addAndGet(10_000); assertTrue(t.beat())
        radios.add(Door.Open(two)); two.send(1.0); two.losses(1); two.settle()
        until { t.snapshot().hackrfOn }
        t.beat()
        val j = t.snapshot()
        assertEquals(1, j.hackrfDrops)
        assertEquals(3, j.lostTimes)                 // the board counts from 0 again
        assertEquals(10, j.longestLostMs)
        assertEquals(10, j.screenOffSeconds)
        assertTrue(j.arrivedPerMille < 300)
        assertTrue(j.events.map { it.what }.containsAll(listOf("The HackRF was unplugged.", "The HackRF is back.")))
        assertFalse(j.events.any { "held up" in it.what })
        t.stop(); assertFalse(t.beat())
        assertEquals(Ended.STOPPED, t.finish().ended)
        assertEquals(2, recorder.starts.get()); assertEquals(2, recorder.ends.get())
        assertEquals(1, t.snapshot().hackrfDrops)
    }

    @Test fun noRadioEndsItWithTheReason() {
        val t = run(TestKind.A); t.start(); t.beat(); Thread.sleep(50)
        clock.addAndGet(21_000)
        assertFalse(t.beat())
        val j = t.finish()
        assertEquals("Not there.", j.why)
        assertEquals(Result.UNFAIR, judge(j).result)
    }

    @Test fun stoppedWhileOpeningStillLetsGo() {
        val hw = FakeIq()
        val inside = java.util.concurrent.CountDownLatch(1); val go = java.util.concurrent.CountDownLatch(1)
        val t = TestRun(TestKind.A, Journal("x", "A", 0, "p", "a", "v"), config, { inside.countDown(); go.await(); Door.Open(hw) }, { Door.Shut("") }, recorder, { Phone(true, 1, false, 1.0, 0) }, clock::get)
        t.start(); inside.await(); t.stop(); go.countDown()
        t.finish()
        assertTrue(hw.stopped)
        assertEquals(recorder.starts.get(), recorder.ends.get())
    }

    @Test fun aFullPhoneEndsIt() {
        val hw = FakeIq(); radios.add(Door.Open(hw))
        val t = run(TestKind.B); t.start(); hw.send(1.0); hw.settle()
        recorder.problem = "Full."; clock.addAndGet(1000)
        assertFalse(t.beat())
        assertEquals("Full.", t.finish().why)
        assertEquals(Result.FAIL, judge(t.snapshot()).result)
    }

    @Test fun theMarauderIsKeptGoingToo() {
        val hw = FakeIq(); val b = FakeBoard(); val b2 = FakeBoard()
        radios.add(Door.Open(hw)); boards.add(Door.Open(b))
        val t = run(TestKind.C); t.start(); hw.send(1.0); hw.settle(); t.beat()
        b.todo.add { it.onReady("v1.22"); it.onHeard(Heard("aa", "n", 1, -40)); it.onHeard(Heard("aa", "n", 1, -50)); null }
        until { t.snapshot().marauderOn }
        clock.addAndGet(3000); t.beat()
        assertEquals(3, t.snapshot().marauderSeconds); assertEquals(1, t.snapshot().networksHeard)
        b.todo.add { End.Gone("The Marauder was unplugged.") }; until { !t.snapshot().marauderOn }
        clock.addAndGet(2000); t.beat(); assertEquals(3, t.snapshot().marauderSeconds)
        boards.add(Door.Open(b2)); b2.todo.add { it.onReady(""); null }; until { t.snapshot().marauderOn }
        assertEquals(1, t.snapshot().marauderDrops)
        assertTrue(t.snapshot().hackrfOn)            // one radio's trouble isn't the other's
        t.stop(); t.finish()
    }

    @Test fun passMarks() {
        val b = Journal("x", "B", 0, "p", "a", "v", ended = Ended.DONE, seconds = 3600, hackrfOn = true, screenOffSeconds = 3590, lostTimes = 6, longestLostMs = 20)
        assertEquals(Result.PASS, judge(b).result)
        assertEquals(Result.FAIL, judge(b.copy(lostTimes = 7)).result)
        assertEquals(Result.PASS, judge(b.copy(lostTimes = null)).result)
        assertEquals(Result.FAIL, judge(b.copy(hackrfOn = false)).result)
        assertEquals(Result.FAIL, judge(b.copy(arrivedPerMille = 900)).result)
        assertEquals(Result.UNFAIR, judge(b.copy(screenOffSeconds = 100)).result)
        assertEquals(Result.FAIL, judge(b.copy(ended = Ended.KILLED, seconds = 900)).result)
        assertEquals(Result.UNFAIR, judge(b.copy(ended = Ended.STOPPED)).result)
        assertEquals(Result.FAIL, judge(b.copy(test = "A", seconds = 600, lostTimes = 1)).result)
        val c = b.copy(test = "C", marauderOn = true, marauderVersion = "v1.22", marauderSeconds = 3590)
        assertEquals(Result.PASS, judge(c).result)
        assertEquals(Result.FAIL, judge(c.copy(marauderDrops = 1)).result)
        assertEquals(Result.FAIL, judge(c.copy(marauderSeconds = 2000)).result)
        assertEquals(Result.UNFAIR, judge(c.copy(marauderOn = false, marauderVersion = "", marauderSeconds = 0)).result)
    }

    @Test fun aPhoneWithoutRoomDoesNotCount() {
        val b = Journal("x", "B", 0, "p", "a", "v", ended = Ended.FAILED, why = PHONE_FULL, seconds = 20, storageMbDropped = 3)
        assertEquals(Verdict(Result.UNFAIR, listOf(PHONE_FULL)), judge(b))
    }

    @Test fun theJournalSurvivesStorage() {
        val j = Journal("x", "B", 5, "p", "a", "v", ended = Ended.KILLED, lostTimes = 2, tempMaxC = 41.5, events = listOf(Event(3, "Hi.")))
        assertEquals(j, Journal.fromJson(j.toJson()))
        assertEquals(j.copy(lostTimes = null), Journal.fromJson(j.copy(lostTimes = null).toJson()))
        assertNull(Journal.fromJson(j.toJson().dropLast(9)))
    }
}
