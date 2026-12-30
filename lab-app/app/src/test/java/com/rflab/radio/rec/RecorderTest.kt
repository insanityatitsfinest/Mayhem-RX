package com.rflab.radio.rec

import com.rflab.radio.core.BoardInfo
import com.rflab.radio.core.Fix
import com.rflab.radio.core.RadioConfig
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.util.concurrent.CountDownLatch
import kotlin.random.Random

class RecorderTest {
    @get:Rule val tmp = TemporaryFolder()

    private val rate = 200_000                  // a part of 1 s is 400,000 bytes
    private val part = 400_000
    private val board = BoardInfo("HackRF One", "0000000000000000457863dc2f3d1b7f", "x")
    private val config = RadioConfig(433_920_000, rate)
    private val folder by lazy { tmp.newFolder("rec") }
    private val private by lazy { tmp.newFolder("private") }

    private fun recorder(keep: Int = 0, free: () -> Long = { Long.MAX_VALUE }, pool: Int = 16 shl 20, nanos: () -> Long = System::nanoTime,
                         open: (File) -> OutputStream = { FileOutputStream(it) }) =
        Recorder(folder, private, 1, keep, nanos = nanos, freeBytes = free, open = open, poolBytes = pool)

    private fun bytes(n: Int, seed: Int = 1) = Random(seed).nextBytes(n)

    /** In uneven pieces, through one buffer that is used again, as the radio does. */
    private fun Recorder.feed(data: ByteArray, at: Long = System.nanoTime(), piece: Int = 30_000) {
        val buf = ByteArray(piece)
        var off = 0
        while (off < data.size) {
            val n = minOf(piece, data.size - off)
            data.copyInto(buf, 0, off, off + n)
            onIq(buf, n, at)
            off += n
        }
    }

    private fun recordings() = folder.listFiles()!!.filter { it.name.endsWith(".cs8") }
    private fun side(f: File) = JSONObject(File(f.path + ".json").readText())
    private fun global(f: File) = side(f).getJSONObject("global")
    /** In the order they were recorded: names only say the second, so by where their bytes are in what was fed. */
    private fun inOrder(all: ByteArray) = recordings().sortedBy { f -> val head = f.readBytes().copyOf(32); (0..all.size - 32).first { i -> (0 until 32).all { all[i + it] == head[it] } } }

    @Test fun partsAreTheBytesInOrder() {
        val data = bytes(part * 2 + 100_000)
        val r = recorder()
        r.onStart(board, config)
        r.feed(data)
        r.close()
        val files = inOrder(data)
        assertEquals(listOf(part, part, 100_000), files.map { it.length().toInt() })
        assertArrayEquals(data, files.map { it.readBytes() }.reduce(ByteArray::plus))
        assertEquals(listOf("complete", "complete", "early"), files.map { global(it).getString("rflab:ended") })
        assertTrue(files[0].name.matches(Regex("\\d{8}-\\d{6}_1b7f-[0-9a-f]{6}_433\\.92MHz_0\\.2Msps\\.cs8")))
        assertTrue(folder.listFiles()!!.none { it.name.endsWith(".part") })
        assertEquals(data.size.toLong(), r.writtenBytes)
        assertEquals(0L, r.droppedBytes)
        assertTrue(global(files[0]).isNull("rflab:lost_samples"))          // the board never counted
    }

    @Test fun keepsOnlyTheNewestWholeOnesOfItsOwn() {
        val other = File(folder, "someone_else.cs8").apply { writeText("ab") }
        val data = bytes(part * 4 + 10_000)
        val r = recorder(keep = 2)
        r.onFix(Fix(12.5, 45.25, 5f, System.currentTimeMillis(), System.nanoTime()))
        r.onStart(board, config)
        r.feed(data)
        r.close()
        assertTrue(other.delete())
        val files = inOrder(data)
        assertArrayEquals(data.copyOfRange(part * 2, data.size), files.map { it.readBytes() }.reduce(ByteArray::plus))
        assertEquals(3, folder.listFiles()!!.count { it.name.endsWith(".json") })
        val rows = private.listFiles()!!.single().readLines().map(::JSONObject)
        assertEquals(files.map { it.name }.toSet(), rows.map { it.getString("key") }.toSet())
        assertEquals("1b7f||lna 16, vga 20|200000|phone", rows[0].getString("gear"))
        assertEquals("here", rows[0].getString("kind"))
    }

    @Test fun slowStorageDropsInsteadOfBlocking() {
        val gate = CountDownLatch(1)
        val r = recorder(pool = 2 shl 16, open = { f ->
            val out = FileOutputStream(f)
            object : OutputStream() {
                override fun write(b: Int) = out.write(b)
                override fun write(b: ByteArray, off: Int, len: Int) { gate.await(); out.write(b, off, len) }
                override fun close() = out.close()
            }
        })
        val data = bytes(300_000)
        r.onStart(board, config)
        r.onLosses(0, 0)
        val t = System.nanoTime()
        r.feed(data)                                       // only two chunks of 65,536 fit
        assertTrue(System.nanoTime() - t < 2_000_000_000)
        assertEquals(300_000L - 131_072, r.droppedBytes)
        gate.countDown()
        while (r.writtenBytes < 131_072) Thread.sleep(5)
        Thread.sleep(50)                                   // the chunks go back to the pool
        val more = bytes(20_000, 2)
        r.feed(more)
        r.onLosses(0, 0)
        r.close()
        val f = recordings().single()
        assertArrayEquals(data.copyOf(131_072) + more, f.readBytes())
        val g = global(f)
        assertEquals(1, g.getInt("rflab:lost_times"))
        assertEquals((300_000 - 131_072) / 2, g.getInt("rflab:longest_gap"))
        assertEquals((300_000 - 131_072) / 2, g.getInt("rflab:lost_samples"))
        assertEquals("browser", g.getString("rflab:lost_at"))
        assertEquals(65_536, side(f).getJSONArray("annotations").getJSONObject(0).getInt("core:sample_start"))
    }

    @Test fun lossesLandInTheirOwnPart() {
        val data = bytes(part * 3)
        val r = recorder()
        r.onStart(board, config)
        var fed = 0
        fun upTo(n: Int, times: Int, longest: Long) { r.feed(data.copyOfRange(fed, n)); fed = n; r.onLosses(times, longest) }
        upTo(200_000, 0, 0)
        upTo(380_000, 0, 0)
        upTo(500_000, 0, 0)                                // clean across the first boundary
        upTo(600_000, 2, 900)                              // inside the second part
        upTo(780_000, 2, 900)
        upTo(900_000, 3, 1000)                             // across the second boundary: told in both
        upTo(part * 3, 3, 1000)
        r.close()
        val (a, b, c) = inOrder(data)
        assertEquals(0, global(a).getInt("rflab:lost_samples"))
        assertFalse(global(a).has("rflab:lost_times"))
        assertEquals(3, global(b).getInt("rflab:lost_times"))
        assertEquals(1000, global(b).getInt("rflab:longest_gap"))
        assertEquals("usb", global(b).getString("rflab:lost_at"))
        assertTrue(global(b).isNull("rflab:lost_samples"))
        assertEquals(1, global(c).getInt("rflab:lost_times"))
        val notes = side(b).getJSONArray("annotations")
        assertEquals(2, notes.length())
        assertEquals(50_000, notes.getJSONObject(0).getInt("core:sample_start"))       // 500,000 to 600,000 bytes
        assertEquals(50_000, notes.getJSONObject(0).getInt("core:sample_count"))
        assertEquals(190_000, notes.getJSONObject(1).getInt("core:sample_start"))
        assertEquals(10_000, notes.getJSONObject(1).getInt("core:sample_count"))
        assertEquals(0, side(c).getJSONArray("annotations").getJSONObject(0).getInt("core:sample_start"))
    }

    @Test fun aFullPhoneStopsSavingAndKeepsCounting() {
        var free = 2_000_000_000L + 100_000
        val r = recorder(free = { free.also { free -= 65_536 } })
        r.onStart(board, config)
        r.feed(bytes(part * 2))
        r.close()
        assertTrue(r.problem!!.contains("2 GB"))
        assertEquals(65_536L, r.writtenBytes)
        assertEquals(part * 2L - 65_536, r.droppedBytes)
        assertEquals("early", global(recordings().single()).getString("rflab:ended"))
    }

    @Test fun startEndStart() {
        val first = bytes(100_000)
        val second = bytes(100_000, 2)
        val r = recorder(keep = 1)
        r.onStart(board, config)
        r.feed(first)
        r.onEnd(true)
        r.onStart(board, config.copy(freqHz = 915_000_000))
        r.feed(second)
        r.onEnd(false)
        r.close()
        r.close()
        val files = recordings().sortedBy { it.name.contains("915MHz") }
        assertArrayEquals(first, files[0].readBytes())
        assertArrayEquals(second, files[1].readBytes())
        assertEquals("early", global(files[0]).getString("rflab:ended"))
    }

    @Test fun noLocationInAnySideFileOrName() {
        var now = 1_000_000_000_000L
        val r = recorder(nanos = { now })
        r.onStart(board, config)
        r.onFix(Fix(12.345678, 45.654321, 7f, 0, now))
        r.feed(bytes(part), now + 1_000_000_000)
        now += 100_000_000_000                             // the next run is far from any fix
        r.onEnd(false)
        r.onStart(board, config)
        r.feed(bytes(part), now)
        r.close()
        for (f in folder.listFiles()!!) {
            assertFalse(f.name.contains("12.345") || f.name.contains("45.654"))
            if (f.name.endsWith(".json")) f.readText().let { assertFalse(it.contains("12.345") || it.contains("45.654") || it.contains("\"lat")) }
        }
        val row = JSONObject(private.listFiles()!!.single().readLines().single())
        assertEquals(12.345678, row.getDouble("lat"), 1e-9)
        assertTrue(row.isNull("db"))
    }

    /** Leaves files for app/src/test/python/read_with_dashboard.py when RFLAB_SAMPLES names a folder. */
    @Test fun samplesForTheDashboard() {
        val out = System.getenv("RFLAB_SAMPLES") ?: return
        val r = Recorder(File(out), private, 1, 0)
        val c = RadioConfig(433_920_000)                    // 2 Msps
        for (lossy in listOf(false, true)) {
            r.onStart(board, if (lossy) c.copy(freqHz = 915_000_000) else c)
            for (i in 1..4) {
                r.feed(bytes(1_000_000, i))
                r.onLosses(if (lossy && i >= 3) 2 else 0, if (lossy && i >= 3) 4096 else 0)
                Thread.sleep(100)
            }
            r.onEnd(false)
        }
        r.close()
    }
}
