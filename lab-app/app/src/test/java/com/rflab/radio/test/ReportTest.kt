package com.rflab.radio.test

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReportTest {
    private val id = "ID-NEVER-SHOWN-42"

    /** Test A, all clean: it passes. Lost samples counted as zero. */
    private fun passing() = Journal(
        id = id, test = "A", startedMs = 1_767_100_000_000L, phone = "Google Pixel 8", android = "16", app = "0.1",
        ended = Ended.DONE, seconds = 600, board = "HackRF One", firmware = "2024.02.1", hackrfOn = true, hackrfDrops = 0,
        lostTimes = 0, longestLostMs = 0, arrivedPerMille = 1000, mbWritten = 1200, screenOffSeconds = 0,
        batteryStart = 80, batteryNow = 79, charged = false, tempStartC = 25.0, tempMaxC = 30.0,
        events = listOf(Event(90, "The screen turned on.")),
    )

    /** Test C, the HackRF dropped off twice, firmware can't count losses: it doesn't pass. */
    private fun failing() = Journal(
        id = id, test = "C", startedMs = 1_767_200_000_000L, phone = "Samsung SM-S911U", android = "15", app = "0.1",
        ended = Ended.DONE, seconds = 3600, board = "HackRF One", firmware = "2022.09.1", hackrfOn = true, hackrfDrops = 2,
        lostTimes = null, longestLostMs = 4200, arrivedPerMille = 997, mbWritten = 7000, screenOffSeconds = 3600,
        marauderOn = true, marauderVersion = "v1.11", marauderSeconds = 3600, networksHeard = 40, marauderDrops = 0,
        gpsOn = true, gpsFixes = 100, gpsLongestWait = 5, batteryStart = 90, batteryNow = 60, charged = true,
        tempStartC = 26.0, tempMaxC = 41.0, events = listOf(Event(754, "The HackRF dropped off, then came back.")),
    )

    /** Test A, Android stopped it after five minutes, the battery was never read (-1). */
    private fun killed() = Journal(
        id = id, test = "A", startedMs = 1_767_300_000_000L, phone = "OnePlus 12", android = "14", app = "0.1",
        ended = Ended.KILLED, why = "The phone ran low on memory.", seconds = 300, board = "", firmware = "", hackrfOn = false,
        hackrfDrops = 0, lostTimes = null, longestLostMs = 0, arrivedPerMille = 1000, mbWritten = 50, screenOffSeconds = 0,
        batteryStart = -1, batteryNow = -1, charged = false, tempStartC = 0.0, tempMaxC = 0.0,
    )

    @Test fun passingReport() {
        val j = passing()
        assertEquals(Result.PASS, judge(j).result)
        val text = reportText(j)
        assertTrue(text.startsWith("RF Lab test report\nTest A: HackRF alone, screen on\n"))
        assertTrue(text.contains("Result: Passed"))
        assertTrue(text.contains("Phone: Google Pixel 8"))
        assertTrue(text.contains("Android: 16"))
        assertTrue(text.contains("App version: 0.1"))
        assertTrue(text.contains("Board: HackRF One"))
        assertTrue(text.contains("Firmware: 2024.02.1"))
        assertTrue(text.contains("Time run: 10 minutes"))
        assertTrue(text.contains("Screen off time: 0 seconds"))
        assertTrue(text.contains("Samples that arrived: 100.0%"))
        assertTrue(text.contains("Times samples were lost: 0"))
        assertFalse(text.contains("Longest gap"))
        assertTrue(text.contains("HackRF drops: 0"))
        assertFalse(text.contains("Marauder"))
        assertTrue(text.contains("GPS: off"))
        assertTrue(text.contains("Battery: 80% at the start, 79% at the end. It was not charging."))
        assertTrue(text.contains("Temperature: 77 °F at the start, highest 86 °F"))
        assertTrue(text.contains("Storage written: 1200 MB"))
        assertTrue(text.contains("At 1:30, The screen turned on."))
        assertFalse(text.contains(id))
    }

    @Test fun failingReport() {
        val j = failing()
        assertEquals(Result.FAIL, judge(j).result)
        val text = reportText(j)
        assertTrue(text.contains("Result: Didn't pass"))
        assertTrue(text.contains("The HackRF dropped off twice."))
        assertTrue(text.contains("Time run: 1 hour"))
        assertTrue(text.contains("Samples that arrived: 99.7%"))
        assertTrue(text.contains("Times samples were lost: the board's firmware can't count this"))
        assertTrue(text.contains("Longest gap: 4.2 seconds"))
        assertTrue(text.contains("Marauder version: v1.11"))
        assertTrue(text.contains("Marauder time listening: 1 hour"))
        assertTrue(text.contains("Networks heard: 40"))
        assertTrue(text.contains("GPS fixes: 100. Longest wait for a fix: 5 seconds"))
        assertTrue(text.contains("Battery: 90% at the start, 60% at the end. It was charging."))
        assertTrue(text.contains("Temperature: 79 °F at the start, highest 106 °F"))
        assertTrue(text.contains("At 12:34, The HackRF dropped off, then came back."))
        assertFalse(text.contains(id))
    }

    @Test fun killedReport() {
        val j = killed()
        assertEquals(Result.FAIL, judge(j).result)
        val text = reportText(j)
        assertTrue(text.contains("Result: Didn't pass"))
        assertTrue(text.contains("How it ended: Android stopped the app. The phone ran low on memory."))
        assertTrue(text.contains("Android stopped the app after 5 minutes."))
        assertTrue(text.contains("Battery: not known at the start, not known at the end. It was not charging."))
        assertTrue(text.contains("Times samples were lost: the board's firmware can't count this"))
        assertTrue(text.contains("Firmware: not known"))
        assertFalse(text.contains("Longest gap"))
        assertTrue(text.contains("Events:\nNone."))
        assertFalse(text.contains(id))
    }

    @Test fun doesNotCountWhenStopped() {
        val j = passing().copy(test = "B", ended = Ended.STOPPED, seconds = 120)
        assertEquals(Result.UNFAIR, judge(j).result)
        assertTrue(reportText(j).contains("Result: Doesn't count"))
    }
}
