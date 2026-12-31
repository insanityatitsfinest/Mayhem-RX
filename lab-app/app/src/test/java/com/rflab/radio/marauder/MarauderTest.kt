package com.rflab.radio.marauder

import com.rflab.radio.core.BoardListener
import com.rflab.radio.core.End
import com.rflab.radio.core.Heard
import com.rflab.radio.usb.Ctl
import com.rflab.radio.usb.FakeLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MarauderTest {
    private val link = FakeLink()
    private val board = Marauder(link, link.ticker)
    private val incoming = ArrayDeque<ByteArray>()
    private val sent = ArrayList<Pair<Long, String>>()

    private class Log : BoardListener {
        var version: String? = null
        val heard = ArrayList<Heard>()
        var alive = 0
        override fun onReady(version: String) { this.version = version }
        override fun onHeard(h: Heard) { heard.add(h) }
        override fun onAlive() { alive++ }
    }

    private val log = Log()

    private fun says(text: String) = incoming.add(text.toByteArray())

    /** Answers the way v1.22 does, until [quiet]. */
    private fun marauder(quiet: () -> Boolean = { false }) {
        link.serialIn = { incoming.removeFirstOrNull() }
        link.onCommand = { c ->
            sent.add(link.ticker.ms to c)
            if (!quiet()) when {
                c == "help" -> says("#help\r\nESP32 Marauder v1.22.0\r\nscanall\r\nsniffbeacon\r\nstopscan\r\n> ")
                c.startsWith("channel") -> says("#$c\r\n${c.substringAfterLast(' ')}\r\n")
                else -> says("#$c\r\n> ")
            }
        }
    }

    private fun stopAt(ms: Long) {
        val next = link.serialIn
        link.serialIn = { if (link.ticker.ms >= ms) board.stop(); next() }
    }

    private fun commands() = sent.map { it.second }

    @Test fun beaconLines() {
        assertEquals(Heard("AA:BB:CC:00:00:01", "Example Home", -40, 6), parseBeacon("-40 Ch: 6 aa:bb:cc:00:00:01 ESSID: Example Home 11 1C"))
        assertEquals(Heard("AA:BB:CC:00:00:02", "", -70, 1), parseBeacon("-70 Ch: 1 aa:bb:cc:00:00:02 ESSID: aa:bb:cc:00:00:02 11 1C"))
        assertEquals(Heard("90:CA:FA:00:00:01", "Home", -60, 6), parseBeacon("> -60 Ch: 6 90:ca:fa:00:00:01 ESSID: Home 11 1C"))
        assertEquals(Heard("90:CA:FA:00:00:01", "My  Cafe Wi-Fi", -87, 11), parseBeacon("-87 Ch: 11 BSSID: 90:ca:fa:00:00:01 ESSID: My  Cafe Wi-Fi"))
        assertEquals(Heard("90:CA:FA:00:00:01", "", -87, 1), parseBeacon("-87 Ch: 1 90:ca:fa:00:00:01 ESSID: "))
        assertNull(parseBeacon("-61 Ch: 6 aa:bb:cc:00:00:01 -> ff:ff:ff:ff:ff:ff"))
        assertNull(parseBeacon("#sniffbeacon"))
    }

    @Test fun hopsGoRoundTheChannels() {
        assertEquals(listOf(1, 6, 11, 2, 1, 6, 11, 3), HOPS.take(8))
        assertEquals((1..11).toSet(), HOPS.toSet())
    }

    @Test fun aWholeRunSendsOnlyListedCommands() {
        marauder()
        var beacons = false
        val answer = link.onCommand
        link.onCommand = { c ->
            answer(c)
            if (c == "sniffbeacon" && !beacons) {
                beacons = true
                says("-40 Ch: 6 aa:bb:cc:00:00:01 ESSID: Exam")   // a line in two pieces
                says("ple Home 11 1C\r\n-70 Ch: 1 aa:bb:cc:00:00:02 ESSID: aa:bb:cc:00:00:02 11 1C\r\n")
            }
        }
        stopAt(60_000)
        assertEquals(End.Stopped, board.run(log))
        assertEquals("v1.22.0", log.version)
        assertEquals(listOf("Example Home", ""), log.heard.map { it.name })
        assertTrue(log.alive > 40)
        assertEquals(listOf("help", "stopscan", "sniffbeacon"), commands().take(3))
        assertEquals("stopscan", commands().last())
        val hops = commands().drop(3).dropLast(1)
        assertEquals(List(hops.size) { "channel -s ${HOPS[it % HOPS.size]}" }, hops)
        assertTrue(hops.size > HOPS.size)
        val allowed = setOf("help", "sniffbeacon", "stopscan") + (1..11).map { "channel -s $it" }
        assertTrue(link.written.toString().removeSuffix("\r\n").split("\r\n").all { it in allowed && !BANNED.containsMatchIn(it) })
        assertTrue(link.closed)
    }

    @Test fun theSerialSetUpLeavesDtrAndRtsReleased() {
        marauder()
        stopAt(2000)
        board.run(log)
        assertEquals(listOf(
            Ctl(0x41, 0x00, 1, 0, null),
            Ctl(0x41, 0x07, 0x0300, 0, null),
            Ctl(0x41, 0x03, 0x0800, 0, null),
            Ctl(0x41, 0x1E, 0, 0, listOf(0x00, 0xC2, 0x01, 0x00)),
            Ctl(0x41, 0x00, 0, 0, null),
        ), link.controls.filter { it.type != 0x80 })
    }

    @Test fun somethingElseIsRefused() {
        link.serialIn = { incoming.removeFirstOrNull() }
        link.onCommand = { sent.add(link.ticker.ms to it); says("#help\r\nunknown command\r\n") }
        assertEquals(End.Refused("This board doesn't answer like a Marauder."), board.run(log))
        assertEquals(listOf("help", "help"), commands())
        assertTrue(link.ticker.ms in 6000L..7000L)
        assertNull(log.version)
    }

    @Test fun aBootingBoardGetsASecondHelp() {
        marauder { link.ticker.ms < 2000 }
        stopAt(8000)
        assertEquals(End.Stopped, board.run(log))
        assertEquals(listOf("help", "help", "stopscan", "sniffbeacon"), commands().take(4))
    }

    @Test fun silenceRestartsOnceThenGivesUp() {
        marauder { link.ticker.ms > 5000 }
        assertTrue(board.run(log) is End.Gone)
        assertEquals(2, commands().count { it == "sniffbeacon" })
        val restart = sent.last { it.second == "sniffbeacon" }.first
        assertTrue(restart in 34_000L..37_000L)
        assertTrue(link.ticker.ms in 64_000L..67_000L)
    }

    @Test fun aPulledCableIsGoneSoon() {
        marauder()
        val next = link.serialIn
        link.serialIn = { if (link.ticker.ms >= 3000) link.unplugged = true; next() }
        assertTrue(board.run(log) is End.Gone)
        assertTrue(link.ticker.ms < 6000)
        assertTrue(link.closed)
    }

    @Test fun aBoardThatRestartsWhileListeningHasDroppedOff() {
        marauder()
        val next = link.serialIn
        var told = false
        link.serialIn = {
            if (!told && link.ticker.ms >= 3000) { told = true; says("rst:0xc (SW_CPU_RESET),boot:0x13 (SPI_FAST_FLASH_BOOT)\r\n") }
            if (link.ticker.ms >= 20_000) board.stop()
            next()
        }
        assertEquals(End.Gone("The Marauder restarted by itself."), board.run(log))
    }

    @Test fun stopBeforeRun() {
        board.stop()
        assertEquals(End.Stopped, board.run(log))
        assertTrue(link.written.isEmpty() && link.closed)
    }
}
