package com.rflab.radio.test

import com.rflab.radio.core.*

/** Whether a radio can be opened right now. */
sealed class Door<out T> {
    data class Open<T>(val radio: T) : Door<T>()
    /** [why]: a sentence for the person, for when it stays shut. */
    data class Shut(val why: String) : Door<Nothing>()
}

/** What the phone says about itself, read once a second. */
data class Phone(val screenOn: Boolean, val battery: Int, val charging: Boolean, val tempC: Double, /** ms the phone has slept since it was switched on */ val sleptMs: Long)

/**
 * One test, from Start to its end. It keeps the radios going: one that drops off is noted and opened again. No Android in here, so it is tested on a PC.
 *
 * Its own threads: one for each radio, and the caller's, which must call [beat] about once a second until it returns false.
 * [now]: ms on a clock that goes on while the phone sleeps. [started] is that clock at Start.
 */
class TestRun(
    private val kind: TestKind,
    first: Journal,
    private val config: RadioConfig,
    private val hackrf: () -> Door<IqRadio>,
    private val marauder: () -> Door<ListeningBoard>,
    private val recorder: IqRecorder,
    private val phone: () -> Phone,
    private val now: () -> Long,
    private val retryMs: Long = 2000,
    private val firstWaitMs: Long = 20_000,
) {
    private val lock = Any()
    private var j = first                       // guarded by lock, as is everything down to `heard`
    private var firstIqAt = -1L                 // now() at the first samples of the test
    private var arrived = 0L                    // bytes
    private var lostBefore = 0                  // by runs of the HackRF that are over
    private var lostNow = 0
    private var counts = false                  // the board has said how many
    private var uncounted = false               // one run of it never did
    private var current: Any? = null            // the radio objects in use
    private var currentBoard: Any? = null
    private var boardReady = false
    private val heard = HashSet<String>()
    private var lastFix = -1L
    private var lastBeat = -1L
    private var slept0 = -1L
    private var shut = ""                       // why the HackRF can't be opened
    private var over = false

    private val startedAt = now()
    private val threads = ArrayList<Thread>()

    fun snapshot(): Journal = synchronized(lock) { j }

    fun start() {
        threads += Thread({ keepHackRf() }, "hackrf").apply { priority = Thread.MAX_PRIORITY }
        if (kind.marauder) threads += Thread({ keepMarauder() }, "marauder")
        threads.forEach { it.isDaemon = true; it.start() }
    }

    /** Stop was pressed. */
    fun stop() = end(Ended.STOPPED, "")

    /** The service has to go for a reason of its own. */
    fun fail(why: String) = end(Ended.FAILED, why)

    fun onFix(fix: Fix) {
        recorder.onFix(fix)
        synchronized(lock) {
            if (over) return
            lastFix = now()
            j = j.copy(gpsFixes = j.gpsFixes + 1)
        }
    }

    /** Measures. False once the test is over: then call [finish]. */
    fun beat(): Boolean {
        val p = phone()
        synchronized(lock) {
            if (over) return false
            val t = now()
            if (slept0 < 0) {
                slept0 = p.sleptMs
                j = j.copy(batteryStart = p.battery, tempStartC = p.tempC)
            }
            j = j.copy(batteryNow = p.battery, tempMaxC = maxOf(j.tempMaxC, p.tempC), charged = j.charged || p.charging, sleptSeconds = ((p.sleptMs - slept0) / 1000).toInt())
            if (firstIqAt < 0) {
                if (t - startedAt > firstWaitMs) return !end(Ended.FAILED, shut.ifEmpty { "No samples came from the HackRF." })
                lastBeat = t
                return true
            }
            val since = if (lastBeat < firstIqAt) firstIqAt else lastBeat
            val was = j.seconds
            val whole = ((t - firstIqAt) / 1000).toInt()
            lastBeat = t
            val step = maxOf(0, whole - was)
            val share = expected(t).let { if (it <= 0) 1000L else arrived * 1000 / it }
            val lost = lostBefore + lostNow
            j = j.copy(
                seconds = whole,
                screenOffSeconds = j.screenOffSeconds + if (p.screenOn) 0 else step,
                marauderSeconds = j.marauderSeconds + if (boardReady) step else 0,
                arrivedPerMille = share.coerceIn(0, 1000).toInt(),
                lostTimes = if (counts && !uncounted) lost else j.lostTimes,
                storageMbDropped = ((recorder.droppedBytes + 999_999) / 1_000_000).toInt(),
                mbWritten = (recorder.writtenBytes / 1_000_000).toInt(),
                networksHeard = heard.size,
                gpsLongestWait = if (j.gpsOn) maxOf(j.gpsLongestWait, ((t - maxOf(lastFix, firstIqAt)) / 1000).toInt()) else 0,
            )
            if (t - since > 15_000) note("The app itself was held up for ${(t - since) / 1000} seconds.")
            recorder.problem?.let { return !end(Ended.FAILED, it) }
            if (whole >= kind.minutes * 60) return !end(Ended.DONE, "")
            return true
        }
    }

    /** Waits for the radios and the last file. Not from the thread that shows things: it can take some seconds. */
    fun finish(): Journal {
        threads.forEach { it.join(8000) }
        recorder.close()
        return synchronized(lock) {
            j = j.copy(mbWritten = (recorder.writtenBytes / 1_000_000).toInt(), storageMbDropped = ((recorder.droppedBytes + 999_999) / 1_000_000).toInt())
            j
        }
    }

    // ------------------------------------------------------------

    /** Bytes that should have come in by now. The read that is on its way isn't missing. */
    private fun expected(t: Long) = maxOf(0L, (t - firstIqAt - 500) * config.rateHz * 2 / 1000)

    /** Always true, so a caller can say `return !end(...)`. */
    private fun end(how: Ended, why: String): Boolean {
        synchronized(lock) {
            if (over) return true
            over = true
            j = j.copy(ended = how, why = why)
            (current as? IqRadio)?.stop()
            (currentBoard as? ListeningBoard)?.stop()
            (lock as Object).notifyAll()
        }
        return true
    }

    private fun note(what: String) {
        if (j.events.size < 200) j = j.copy(events = j.events + Event(j.seconds, what))
    }

    /** Waits, or less when the test ends. */
    private fun pause(ms: Long) = synchronized(lock) { if (!over) (lock as Object).wait(ms) }

    private fun keepHackRf() {
        while (true) {
            if (synchronized(lock) { over }) return
            val radio = when (val d = runCatching { hackrf() }.getOrElse { Door.Shut("The HackRF couldn't be opened.") }) {
                is Door.Shut -> { synchronized(lock) { shut = d.why }; pause(retryMs); continue }
                is Door.Open -> d.radio
            }
            synchronized(lock) {
                current = radio
                if (over) radio.stop()                  // it still has to run, to close itself
            }
            var streamed = false
            var said = false
            val end = runCatching {
                radio.run(config, object : IqListener {
                    override fun onStart(board: BoardInfo, config: RadioConfig) {
                        recorder.onStart(board, config)
                        synchronized(lock) { j = j.copy(board = board.name, firmware = board.firmware) }
                    }
                    override fun onIq(data: ByteArray, len: Int, nanos: Long) {
                        recorder.onIq(data, len, nanos)
                        synchronized(lock) {
                            if (over) return
                            if (firstIqAt < 0) firstIqAt = now()
                            arrived += len
                            if (!streamed) {
                                streamed = true
                                if (j.hackrfDrops > 0) note("The HackRF is back.")
                                j = j.copy(hackrfOn = true)
                            }
                        }
                    }
                    override fun onLosses(times: Int, longestSamples: Long) {
                        recorder.onLosses(times, longestSamples)
                        synchronized(lock) {
                            if (over) return
                            said = true
                            counts = true
                            if (times > lostNow) note(if (times - lostNow == 1) "The HackRF lost some samples." else "The HackRF lost samples ${times(times - lostNow)}.")
                            lostNow = times
                            j = j.copy(longestLostMs = maxOf(j.longestLostMs, (longestSamples * 1000 / config.rateHz).toInt()))
                        }
                    }
                })
            }.getOrElse { End.Gone("The HackRF stopped: ${it.message}") }
            recorder.onEnd(end !is End.Stopped)
            synchronized(lock) {
                current = null
                lostBefore += lostNow
                lostNow = 0
                if (over) return
                if (streamed && !said) uncounted = true
                j = j.copy(hackrfOn = false)
                val why = when (end) { is End.Gone -> end.why; is End.Refused -> end.why; End.Stopped -> "The HackRF stopped." }
                shut = why
                if (streamed) {
                    j = j.copy(hackrfDrops = j.hackrfDrops + 1)
                    note(why)
                }
            }
            pause(retryMs)
        }
    }

    private fun keepMarauder() {
        while (true) {
            if (synchronized(lock) { over }) return
            val board = when (val d = runCatching { marauder() }.getOrElse { Door.Shut("The Marauder couldn't be opened.") }) {
                is Door.Shut -> { pause(retryMs); continue }
                is Door.Open -> d.radio
            }
            synchronized(lock) {
                currentBoard = board
                if (over) board.stop()
            }
            var ready = false
            val end = runCatching {
                board.run(object : BoardListener {
                    override fun onReady(version: String) = synchronized(lock) {
                        if (over) return
                        ready = true
                        boardReady = true
                        if (j.marauderDrops > 0) note("The Marauder is back.")
                        j = j.copy(marauderOn = true, marauderVersion = version.ifEmpty { "version not known" })
                    }
                    override fun onHeard(h: Heard) { synchronized(lock) { if (heard.size < 20_000) heard.add(h.address) } }
                    override fun onAlive() {}
                })
            }.getOrElse { End.Gone("The Marauder stopped: ${it.message}") }
            synchronized(lock) {
                currentBoard = null
                if (over) return
                boardReady = false
                j = j.copy(marauderOn = false)
                val why = when (end) { is End.Gone -> end.why; is End.Refused -> end.why; End.Stopped -> "The Marauder stopped." }
                if (ready) j = j.copy(marauderDrops = j.marauderDrops + 1)
                if (j.events.lastOrNull()?.what != why) note(why)
            }
            pause(retryMs)
        }
    }
}
