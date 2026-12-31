package com.rflab.radio.test

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The words for a verdict. The same in the list and in the report. */
fun verdictWords(r: Result): String = when (r) {
    Result.PASS -> "Passed"
    Result.FAIL -> "Didn't pass"
    Result.UNFAIR -> "Doesn't count"
}

/** For example "December 30, 2026 at 2:05 PM", in the phone's own time zone. */
fun whenText(ms: Long): String =
    DateTimeFormatter.ofPattern("MMMM d, yyyy 'at' h:mm a", Locale.US).format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))

/** For example "1 hour 5 minutes" or "42 seconds". */
fun spanText(seconds: Int): String {
    val s = maxOf(0, seconds)
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    val parts = ArrayList<String>()
    if (h > 0) parts += "$h hour${plural(h)}"
    if (m > 0) parts += "$m minute${plural(m)}"
    if (h == 0 && (m == 0 || sec > 0)) parts += "$sec second${plural(sec)}"
    return parts.joinToString(" ")
}

/** For the timers on screen: "4:05", or "1:04:05" from an hour on. */
fun clockText(seconds: Int): String {
    val s = maxOf(0, seconds)
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(Locale.US, h, m, sec) else "%d:%02d".format(Locale.US, m, sec)
}

/** For example "99.8%". [perMille] is out of 1000. */
fun percentText(perMille: Int): String = "%.1f%%".format(Locale.US, perMille / 10.0)

private fun plural(n: Int) = if (n == 1) "" else "s"
private fun String.orNotKnown() = ifEmpty { "not known" }
private fun fahrenheit(c: Double) = "%.0f".format(Locale.US, c * 9 / 5 + 32)

private fun endedWords(j: Journal): String = when (j.ended) {
    Ended.RUNNING -> "Still running."
    Ended.DONE -> "It finished."
    Ended.STOPPED -> "You stopped it."
    Ended.FAILED -> j.why.ifEmpty { "It stopped on its own." }
    Ended.KILLED -> "Android stopped the app." + if (j.why.isEmpty()) "" else " ${j.why}"
}

/** The plain text report for one test. Never holds the journal's id, and never a place. */
fun reportText(j: Journal): String {
    val v = judge(j)
    val kind = TestKind.of(j.test)
    val out = ArrayList<String>()
    out += "RF Lab test report"
    out += "Test ${j.test}: ${kind?.title ?: "This test isn't known to this version of the app"}"
    out += "Started: ${whenText(j.startedMs)}"
    out += "Result: ${verdictWords(v.result)}"
    out += "How it ended: ${endedWords(j)}"
    if (v.reasons.isNotEmpty()) {
        out += ""
        out += "Reasons:"
        out += v.reasons
    }
    out += ""
    out += "Phone: ${j.phone.orNotKnown()}"
    out += "Android: ${j.android.orNotKnown()}"
    out += "App version: ${j.app.orNotKnown()}"
    out += "Board: ${j.board.orNotKnown()}"
    out += "Firmware: ${j.firmware.orNotKnown()}"
    out += "Time run: ${spanText(j.seconds)}"
    out += "Screen off time: ${spanText(j.screenOffSeconds)}"
    out += "Samples that arrived: ${percentText(j.arrivedPerMille)}"
    val lost = j.lostTimes?.toString() ?: "the board's firmware can't count this"
    out += "Times samples were lost: $lost"
    if (j.longestLostMs > 0) out += "Longest gap: ${"%.1f".format(Locale.US, j.longestLostMs / 1000.0)} seconds"
    out += "HackRF drops: ${j.hackrfDrops}"
    if (kind?.marauder == true) {
        out += "Marauder version: ${if (j.marauderVersion.isEmpty()) "never answered" else j.marauderVersion}"
        out += "Marauder time listening: ${spanText(j.marauderSeconds)}"
        out += "Marauder drops: ${j.marauderDrops}"
        out += "Networks heard: ${j.networksHeard}"
    }
    out += if (!j.gpsOn) "GPS: off" else "GPS fixes: ${j.gpsFixes}. Longest wait for a fix: ${spanText(j.gpsLongestWait)}"
    val batteryStart = if (j.batteryStart < 0) "not known" else "${j.batteryStart}%"
    val batteryEnd = if (j.batteryNow < 0) "not known" else "${j.batteryNow}%"
    out += "Battery: $batteryStart at the start, $batteryEnd at the end. " + if (j.charged) "It was charging." else "It was not charging."
    out += "Temperature: ${fahrenheit(j.tempStartC)} °F at the start, highest ${fahrenheit(j.tempMaxC)} °F"
    out += "Storage written: ${j.mbWritten} MB"
    out += ""
    out += "Events:"
    if (j.events.isEmpty()) out += "None."
    j.events.forEach { out += "At ${clockText(it.second)}, ${it.what}" }
    return out.joinToString("\n")
}
