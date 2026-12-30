package com.rflab.radio.usb

import com.rflab.radio.core.BoardInfo
import com.rflab.radio.core.End
import com.rflab.radio.core.IqListener
import com.rflab.radio.core.RadioConfig
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HackRfTest {
    private val ticker = FakeTicker()
    private val link = FakeLink(ticker)
    private val radio = HackRf(link, "abc123", ticker)

    private class Heard : IqListener {
        var board: BoardInfo? = null
        var startedAfter = -1
        val data = ArrayList<Byte>()
        val losses = ArrayList<Pair<Int, Long>>()
        var link: FakeLink? = null
        override fun onStart(board: BoardInfo, config: RadioConfig) {
            this.board = board
            assertNull("reads were queued before onStart", link?.readsStarted)
        }
        override fun onIq(data: ByteArray, len: Int, nanos: Long) { if (this.data.size < 16) this.data.addAll(data.copyOf(len).toList()) }
        override fun onLosses(times: Int, longestSamples: Long) { losses.add(times to longestSamples) }
    }

    private val heard = Heard().also { it.link = link }

    private fun m0(b: ByteArray, shortfalls: Long, longest: Long) {
        b.fill(0)
        for (i in 0..3) { b[16 + i] = (shortfalls shr (8 * i)).toByte(); b[20 + i] = (longest shr (8 * i)).toByte() }
    }

    /** [reads] buffers of data, then stop. */
    private fun dataThenStop(reads: Int) {
        var n = 0
        link.read = { b ->
            if (++n > reads) { radio.stop(); UsbLink.NOTHING }
            else { b[0] = -128; b[1] = 127; b[2] = -1; b[3] = 0; 4 }
        }
    }

    private fun le(a: Int, b: Int) = List(8) { ((if (it < 4) a else b) shr (8 * (it % 4))) and 0xff }
    private fun o(request: Int, value: Int = 0, index: Int = 0, data: List<Int>? = null) = Ctl(0x40, request, value, index, data)
    private fun i(request: Int, index: Int = 0) = Ctl(0xC0, request, 0, index, null)

    @Test fun theExactRequestsOfARun() {
        dataThenStop(1)
        assertEquals(End.Stopped, radio.run(RadioConfig(433_920_000), heard))
        val rate = o(6, data = le(2_000_000, 1))
        val bb = o(7, 1_750_000 and 0xffff, 1_750_000 shr 16)
        val freq = o(16, data = le(433, 920_000))
        val gains = listOf(o(17, 0), i(19, 16), i(20, 20))
        val expected = listOf(i(14), i(15), o(1, 0), o(29, 0), o(23, 0), rate, bb, freq) + gains + o(1, 1) +
            o(16, data = le(434, 920_000)) + freq + gains + o(23, 0) +
            i(41) + i(41) +                 // the baseline, and at the first data
            o(1, 0) + o(17, 0) + o(23, 0)
        assertEquals(expected, link.controls)
        assertEquals(16 to 65536, link.readsStarted)
        assertTrue(link.readsStopped && link.closed)
        assertEquals(0, link.bulkWrites)
    }

    @Test fun samplesPassUntouched() {
        dataThenStop(1)
        link.answer = { c, d -> if (c.request == 15) { "2024.02.1".toByteArray().copyInto(d!!); 9 } else if (c.request == 14) { d!![0] = 2; 1 } else null }
        radio.run(RadioConfig(100_000_000), heard)
        assertArrayEquals(byteArrayOf(-128, 127, -1, 0), heard.data.toByteArray())
        assertEquals(BoardInfo("HackRF One", "abc123", "2024.02.1"), heard.board)
    }

    @Test fun lossesAreCountedFromBringUp() {
        var asked = 0
        link.answer = { c, d ->
            if (c.request != 41) null else {
                when (++asked) {
                    1 -> m0(d!!, 3, 1000)          // after bring-up
                    2 -> m0(d!!, 3, 200_000)       // the start-up stretch, now over
                    3 -> m0(d!!, 3, 200_000)
                    4 -> m0(d!!, 5, 200_000)
                    else -> m0(d!!, 6, 300_000)
                }
                40
            }
        }
        dataThenStop(200)   // 3.2 s
        radio.run(RadioConfig(100_000_000), heard)
        assertEquals(listOf(0 to 0L, 2 to 0L, 3 to 150_000L), heard.losses)
    }

    @Test fun oldFirmwareNeverReportsLosses() {
        link.answer = { c, _ -> if (c.request == 41) -1 else null }
        dataThenStop(200)
        assertEquals(End.Stopped, radio.run(RadioConfig(100_000_000), heard))
        assertTrue(heard.losses.isEmpty())
        assertEquals(1, link.controls.count { it.request == 41 })
    }

    @Test fun parsesTheBoardCounters() {
        val b = ByteArray(40)
        m0(b, 0xfffffffeL, 65536)
        assertEquals(M0State(0xfffffffeL, 65536), parseM0State(b, 40))
        assertNull(parseM0State(b, 39))
        assertNull(parseM0State(b, -1))
    }

    @Test fun amplifierAndAntennaPowerStayOffAndItNeverTransmits() {
        for (rate in listOf(1_000_000, 2_000_000, 20_000_000)) {
            val l = FakeLink()
            val r = HackRf(l, "", l.ticker)
            var n = 0
            l.read = { if (++n > 100) r.stop(); 4 }
            r.run(RadioConfig(2_400_000_000, rate, 99, 99), Heard())
            assertTrue(l.controls.filter { it.request == 17 || it.request == 23 }.all { it.value == 0 && it.type == 0x40 })
            assertTrue(l.controls.filter { it.request == 1 }.all { it.value == 0 || it.value == 1 })
            assertTrue(l.controls.all { it.request in setOf(1, 6, 7, 14, 15, 16, 17, 19, 20, 23, 29, 41) })
            assertEquals(listOf(40, 62), listOf(19, 20).map { q -> l.controls.first { it.request == q }.index })
            assertEquals(0, l.bulkWrites)
        }
    }

    @Test fun aPulledCableEndsAsGoneWithoutSpinning() {
        var n = 0
        link.read = { if (++n == 3) link.unplugged = true; 4 }
        assertTrue(radio.run(RadioConfig(100_000_000), heard) is End.Gone)
        assertEquals(3, n)
        assertTrue(ticker.ms < 1000)
        assertTrue(link.closed && link.readsStopped)
    }

    @Test fun threeSecondsOfNothingIsGone() {
        for (nothing in listOf(UsbLink.NOTHING, 0)) {
            val l = FakeLink()
            l.read = { nothing }
            assertTrue(HackRf(l, "", l.ticker).run(RadioConfig(100_000_000), Heard()) is End.Gone)
            assertTrue(l.ticker.ms in 3000L..4000L)
        }
    }

    @Test fun aFailedSettingIsGoneAndNothingStarts() {
        val fails = listOf<(Ctl) -> Boolean>({ it.request == 1 && it.value == 1 }, { it.request == 6 }, { it.request == 16 }, { it.request == 19 })
        for (bad in fails) {
            val l = FakeLink()
            l.answer = { c, _ -> if (bad(c)) -1 else null }
            val h = Heard()
            assertTrue(HackRf(l, "", l.ticker).run(RadioConfig(100_000_000), h) is End.Gone)
            assertNull(h.board)
            assertNull(l.readsStarted)
            assertEquals(listOf(1 to 0, 17 to 0, 23 to 0), l.controls.takeLast(3).map { it.request to it.value })
            assertTrue(l.closed)
        }
    }

    @Test fun anotherAppHasIt() {
        link.claimable = false
        assertTrue(radio.run(RadioConfig(100_000_000), heard) is End.Refused)
        assertTrue("the other app's radio was touched", link.controls.all { it.type == 0x80 })
        assertTrue(link.closed)
    }

    @Test fun stopBeforeRun() {
        radio.stop()
        radio.stop()
        assertEquals(End.Stopped, radio.run(RadioConfig(100_000_000), heard))
        assertTrue(link.controls.isEmpty() && link.closed)
    }
}
