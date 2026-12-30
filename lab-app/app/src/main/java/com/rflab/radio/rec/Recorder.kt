package com.rflab.radio.rec

import com.rflab.radio.core.BoardInfo
import com.rflab.radio.core.Fix
import com.rflab.radio.core.IqRecorder
import com.rflab.radio.core.RadioConfig
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.security.SecureRandom
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** Bytes that stay free on the phone. */
private const val SPARE = 2_000_000_000L
private const val CHUNK = 1 shl 16

/**
 * Writes what a radio hears into [folder], as files the lab's dashboard reads: parts of [partSeconds], each with a side file, only the newest
 * [keepParts] kept (0: all). [private] is where the track goes. The radio's thread only copies into a pool of [poolBytes]; a writer
 * thread does everything with the disk. Positions below are bytes that arrived since onStart, dropped ones included.
 */
class Recorder(
    private val folder: File,
    private: File,
    private val partSeconds: Int = 60,
    private val keepParts: Int = 2,
    private val wallMs: () -> Long = System::currentTimeMillis,
    private val nanos: () -> Long = System::nanoTime,
    private val freeBytes: () -> Long = { folder.usableSpace },
    private val open: (File) -> OutputStream = { FileOutputStream(it) },
    poolBytes: Int = 16 shl 20,
) : IqRecorder {
    private sealed interface Msg
    private class Chunk : Msg {
        val data = ByteArray(CHUNK)
        var len = 0
        var pos = 0L
    }
    private class Start(val run: Run) : Msg
    private class Losses(val pos: Long, val times: Int, val longest: Long) : Msg
    private class Finish(val pos: Long) : Msg
    private data object Quit : Msg

    /** The board's count rose between positions [from] and [to]. */
    private class Rise(val from: Long, val to: Long, val times: Int, val longest: Long)
    private class Gap(val from: Long, var to: Long)

    private class Part(val start: Long, var end: Long) {
        var reach = start
        var bytes = 0L
        var file: File? = null
        var out: OutputStream? = null
        val gaps = ArrayList<Gap>()
    }

    private class Run(val board: BoardInfo, val config: RadioConfig) {
        // Set by the radio's thread before the first chunk is handed over
        var wall0 = 0.0             // ms since 1970 of the first sample
        var nanos0 = 0L
        var arrived = 0L
        var heard = false
        // The writer's own
        var pos = 0L
        var part: Part? = null
        val pending = ArrayList<Part>()
        val rises = ArrayList<Rise>()
        var lossPos = -1L
        var times = 0
        var longest = 0L
    }

    private val lock = ReentrantLock()
    private val ready = lock.newCondition()
    private val free = java.util.ArrayDeque<Chunk>(maxOf(1, poolBytes / CHUNK))
    private val queue = java.util.ArrayDeque<Msg>(maxOf(1, poolBytes / CHUNK) + 64)
    private var current: Chunk? = null      // guarded by lock, as is live and closed
    private var live: Run? = null
    private var closed = false

    private val dropped = AtomicLong()
    private val written = AtomicLong()
    @Volatile private var trouble: String? = null
    override val droppedBytes: Long get() = dropped.get()
    override val writtenBytes: Long get() = written.get()
    override val problem: String? get() = trouble

    private val track = Track(private, nanos)
    private val saved = ArrayDeque<File>()  // the writer's own: parts of this recorder, oldest first
    private val random = SecureRandom()
    private val writer: Thread

    init {
        require(partSeconds > 0 && keepParts >= 0)
        repeat(maxOf(1, poolBytes / CHUNK)) { free.add(Chunk()) }
        writer = Thread({ write() }, "iq-writer").apply { isDaemon = true; start() }
    }

    // ------------------------------------------------------------ the radio's side

    override fun onStart(board: BoardInfo, config: RadioConfig) = lock.withLock {
        if (closed) return
        finishRun()
        val run = Run(board, config)
        live = run
        send(Start(run))
    }

    override fun onIq(data: ByteArray, len: Int, nanos: Long) = lock.withLock {
        val run = live ?: return
        val n = len and 1.inv()
        if (n <= 0) return
        if (!run.heard) {
            val before = n / 2 * 1e9 / run.config.rateHz
            run.nanos0 = nanos - before.toLong()
            run.wall0 = wallMs() - (this.nanos() - nanos) / 1e6 - before / 1e6
            run.heard = true
        }
        var off = 0
        while (off < n) {
            var c = current
            if (c == null) {
                c = free.poll()
                if (c == null) {                    // storage is too slow. The next chunk's position shows where
                    dropped.addAndGet((n - off).toLong())
                    break
                }
                c.len = 0
                c.pos = run.arrived + off
                current = c
            }
            val take = minOf(n - off, CHUNK - c.len)
            System.arraycopy(data, off, c.data, c.len, take)
            c.len += take
            off += take
            if (c.len == CHUNK) {
                current = null
                send(c)
            }
        }
        run.arrived += n
    }

    override fun onLosses(times: Int, longestSamples: Long) = lock.withLock {
        val run = live ?: return
        send(Losses(run.arrived, times, longestSamples))
    }

    /** [early] isn't needed: a part says itself whether it got its full length. */
    override fun onEnd(early: Boolean) = lock.withLock { finishRun() }

    override fun onFix(fix: Fix) = track.fix(fix)

    override fun close() {
        lock.withLock {
            if (!closed) {
                finishRun()
                closed = true
                send(Quit)
            }
        }
        writer.join()
    }

    private fun finishRun() {
        val run = live ?: return
        current?.let { send(it) }
        current = null
        send(Finish(run.arrived))
        live = null
    }

    private fun send(m: Msg) {
        queue.add(m)
        ready.signal()
    }

    // ------------------------------------------------------------ the writer's side

    private fun write() {
        var run: Run? = null
        while (true) {
            val m = lock.withLock {
                while (queue.isEmpty()) ready.awaitUninterruptibly()
                queue.poll()!!
            }
            try {
                when (m) {
                    is Quit -> return
                    is Start -> run = m.run
                    is Chunk -> run?.let { r ->
                        advance(r, m.pos, null, 0)
                        advance(r, m.pos + m.len, m.data, 0)
                    }
                    is Losses -> run?.let { r ->
                        if (m.times > r.times) r.rises.add(Rise(maxOf(0L, r.lossPos), m.pos, m.times - r.times, m.longest))
                        r.times = maxOf(r.times, m.times)
                        r.longest = maxOf(r.longest, m.longest)
                        r.lossPos = m.pos
                    }
                    is Finish -> run?.let { r ->
                        advance(r, m.pos, null, 0)     // what was dropped at the very end
                        closePart(r)
                        settle(r, true)
                        run = null
                    }
                }
                run?.let { settle(it, false) }
            } catch (e: Exception) {                   // this thread must go on
                if (trouble == null) trouble = "Saving stopped because the recording couldn't be written."
            } finally {
                if (m is Chunk) lock.withLock { free.add(m) }
            }
        }
    }

    /** Takes the run up to position [to], with the bytes from [data], or with a gap when there are none. */
    private fun advance(run: Run, to: Long, data: ByteArray?, offset: Int) {
        var off = offset
        val size = partSeconds.toLong() * run.config.rateHz * 2
        while (run.pos < to) {
            if (trouble != null) {
                if (data != null) dropped.addAndGet(to - run.pos)      // still counted
                run.pos = to
                return
            }
            val part = run.part ?: (run.pos / size * size).let { Part(it, it + size) }.also { run.part = it }
            val n = (minOf(to, part.end) - run.pos).toInt()
            if (data == null) {
                val last = part.gaps.lastOrNull()
                if (last != null && last.to == run.pos) last.to += n else part.gaps.add(Gap(run.pos, run.pos + n))
            } else {
                if (!store(part, data, off, n)) {
                    closePart(run)
                    continue
                }
                off += n
            }
            run.pos += n
            part.reach = run.pos
            if (run.pos == part.end) closePart(run)
        }
    }

    private fun store(part: Part, data: ByteArray, off: Int, n: Int): Boolean {
        try {
            folder.mkdirs()
            if (freeBytes() - n < SPARE) {
                trouble = "Saving stopped because the phone has less than 2 GB free."
                return false
            }
            val out = part.out ?: run {
                val f = File(folder, ".${hex()}.part")
                part.file = f
                open(f).also { part.out = it }
            }
            out.write(data, off, n)
            part.bytes += n
            written.addAndGet(n.toLong())
            return true
        } catch (e: IOException) {
            trouble = "Saving stopped because the phone's storage gave an error."
            return false
        }
    }

    private fun closePart(run: Run) {
        val part = run.part ?: return
        run.part = null
        try {
            part.out?.close()
        } catch (e: IOException) {
            if (trouble == null) trouble = "Saving stopped because the phone's storage gave an error."
        }
        if (part.bytes > 0) run.pending.add(part) else part.file?.delete()
    }

    /** A part gets its name once the board has said what it lost up to its end, or clearly won't. */
    private fun settle(run: Run, all: Boolean) {
        while (run.pending.isNotEmpty()) {
            val p = run.pending.first()
            if (!all && trouble == null && run.lossPos < p.reach && run.pos < p.reach + 6L * run.config.rateHz) return
            run.pending.removeAt(0)
            finish(run, p)
        }
    }

    private fun finish(run: Run, p: Part) {
        val temp = p.file ?: return
        // A write that failed may have left more or half a sample behind
        val size = temp.length() and 1L.inv()
        if (size == 0L) {
            temp.delete()
            return
        }
        if (size != temp.length()) java.io.RandomAccessFile(temp, "rw").use { it.setLength(size) }
        val n = size / 2
        val rate = run.config.rateHz
        val mhz = run.config.freqHz / 1e6

        fun inFile(pos: Long): Long = (pos - p.start - p.gaps.sumOf { maxOf(0L, minOf(it.to, pos) - it.from) }) / 2
        fun note(at: Long, count: Long, where: String): Map<String, Any> {
            val a = at.coerceIn(0L, n - 1)
            return linkedMapOf("core:sample_start" to a, "core:sample_count" to count.coerceIn(1L, n - a), "core:label" to "samples lost in here", "rflab:lost_at" to where)
        }

        var times = 0L
        var longest = 0L
        val notes = ArrayList<Map<String, Any>>()
        // The count doesn't say the exact spot: a rise whose stretch reaches into two parts is told in both
        for (r in run.rises) if (r.to > p.start && r.from < p.reach) {
            times += r.times
            longest = maxOf(longest, r.longest)
            val a = inFile(maxOf(r.from, p.start))
            notes.add(note(a, inFile(minOf(r.to, p.reach)) - a, "usb"))
        }
        val atBoard = times > 0
        for (g in p.gaps) {
            times++
            longest = maxOf(longest, (g.to - g.from) / 2)
            notes.add(note(inFile(g.from), 1, "browser"))       // the dashboard's word for "the receiving end fell behind"
        }
        notes.sortBy { it["core:sample_start"] as Long }
        val counted = run.lossPos >= p.reach
        val here = p.gaps.sumOf { (it.to - it.from) / 2 }
        val serial = run.board.serial.filter { it in '0'..'9' || it in 'a'..'z' || it in 'A'..'Z' }.takeLast(4)
        val gain = "lna ${run.config.lnaDb}, vga ${run.config.vgaDb}"
        val complete = p.reach == p.end
        val before = p.start / 2 * 1.0 / rate                   // seconds from the run's first sample
        val startMs = run.wall0 + before * 1000

        val global = linkedMapOf<String, Any?>(
            "core:version" to "1.2.0", "core:datatype" to "ci8", "core:sample_rate" to rate, "core:recorder" to "RF Lab",
            "core:extensions" to listOf(linkedMapOf("name" to "rflab", "version" to "1.0.0", "optional" to true)),
            "rflab:board" to serial, "rflab:gain" to gain, "rflab:ended" to if (complete) "complete" else "early",
            "rflab:lost_samples" to if (counted && !atBoard) here else null,
        )
        if (times > 0) {
            global["rflab:lost_at"] = if (atBoard) "usb" else "browser"
            global["rflab:lost_times"] = times
            global["rflab:longest_gap"] = longest
        }
        val side = json(linkedMapOf(
            "global" to global,
            "captures" to listOf(linkedMapOf("core:sample_start" to 0, "core:frequency" to Math.round(mhz * 1e6), "core:datetime" to utc(startMs.toLong()))),
            "annotations" to notes,
        ))

        var file: File
        do {
            val stamp = STAMP.format(Instant.ofEpochMilli(startMs.toLong()).atZone(ZoneId.systemDefault()))
            file = File(folder, "${stamp}_${if (serial.isEmpty()) "" else "$serial-"}${hex()}_${short4(mhz)}MHz_${short4(rate / 1e6)}Msps.cs8")
        } while (file.exists())
        // The side file first, so a recording is never seen without it
        val sideFile = File(folder, file.name + ".json")
        val tmp = File(folder, ".${hex()}.part")
        try {
            tmp.writeText(side)
            if (!tmp.renameTo(sideFile)) tmp.delete()
        } catch (e: IOException) {              // a full phone: the recording itself matters more
            tmp.delete()
        }
        if (!temp.renameTo(file)) {
            sideFile.delete()
            trouble = "Saving stopped because a recording couldn't be given its name."
            return
        }
        val a = run.nanos0 + (before * 1e9).toLong()
        track.part(
            file.name, a, a + (n * 1e9 / rate).toLong() + (here * 1e9 / rate).toLong(), startMs / 1000, mhz,
            "$serial||$gain${if (rate == 2_000_000) "" else "|" + rateG(rate)}|phone",
        )
        // Parts cut short count too: a cable that keeps dropping out would fill the phone with them
        saved.addLast(file)
        while (keepParts > 0 && saved.size > keepParts) {
            val old = saved.removeFirst()
            old.delete()
            File(folder, old.name + ".json").delete()
            track.drop(old.name)
        }
    }

    private fun hex() = ByteArray(3).also { random.nextBytes(it) }.joinToString("") { "%02x".format(Locale.ROOT, it) }

    private fun utc(ms: Long) = ISO.format(Instant.ofEpochMilli(ms))

    private companion object {
        val STAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss", Locale.US)
        val ISO: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).withZone(ZoneOffset.UTC)
    }
}
