package com.rflab.radio.test

import com.rflab.radio.core.PHONE_FULL
import org.json.JSONArray
import org.json.JSONObject

/** The three tests. [id] is what is stored. */
enum class TestKind(val id: String, val minutes: Int, val title: String, val marauder: Boolean, val screenOff: Boolean, val gps: Boolean) {
    A("A", 10, "HackRF alone, screen on", false, false, false),
    B("B", 60, "HackRF alone, screen off", false, true, true),
    C("C", 60, "HackRF and Marauder, screen off", true, true, true);

    companion object { fun of(id: String) = entries.firstOrNull { it.id == id } }
}

/** How a test ended. */
enum class Ended { RUNNING, DONE, STOPPED, FAILED, KILLED }

/** One thing that went wrong, or came back: how many seconds into the test, and what, in plain words. */
data class Event(val second: Int, val what: String)

/**
 * Everything measured in one test. Written to the phone every few seconds, so a test that Android kills still tells how far it got.
 * It never holds a place: only how many GPS fixes came and the longest wait for one.
 */
data class Journal(
    val id: String,
    val test: String,
    val startedMs: Long,
    val phone: String,
    val android: String,
    val app: String,
    val ended: Ended = Ended.RUNNING,
    /** Why it ended, when it didn't simply finish. A sentence. */
    val why: String = "",
    /** Seconds from the first samples until now, also while the phone slept. */
    val seconds: Int = 0,
    val board: String = "",
    val firmware: String = "",
    /** Whether the HackRF is sending samples right now, or was at the end. */
    val hackrfOn: Boolean = false,
    /** Times it stopped by itself. */
    val hackrfDrops: Int = 0,
    /** Times the board had to throw samples away, or null when its firmware can't count. */
    val lostTimes: Int? = null,
    /** The longest such stretch in ms, 0 when not known. */
    val longestLostMs: Int = 0,
    /** Samples that arrived, out of 1000 that should have. */
    val arrivedPerMille: Int = 1000,
    /** Times and megabytes that storage was too slow for. */
    val storageMbDropped: Int = 0,
    val mbWritten: Int = 0,
    val marauderOn: Boolean = false,
    val marauderVersion: String = "",
    val marauderDrops: Int = 0,
    val marauderSeconds: Int = 0,
    val networksHeard: Int = 0,
    val gpsOn: Boolean = false,
    val gpsFixes: Int = 0,
    val gpsLongestWait: Int = 0,
    val screenOffSeconds: Int = 0,
    /** Seconds in which the whole phone was asleep although the app asked it not to. */
    val sleptSeconds: Int = 0,
    val batteryStart: Int = -1,
    val batteryNow: Int = -1,
    val charged: Boolean = false,
    val tempStartC: Double = 0.0,
    val tempMaxC: Double = 0.0,
    val events: List<Event> = emptyList(),
) {
    fun toJson(): String = JSONObject().apply {
        put("id", id); put("test", test); put("startedMs", startedMs); put("phone", phone); put("android", android); put("app", app)
        put("ended", ended.name); put("why", why); put("seconds", seconds); put("board", board); put("firmware", firmware)
        put("hackrfOn", hackrfOn); put("hackrfDrops", hackrfDrops); if (lostTimes != null) put("lostTimes", lostTimes)
        put("longestLostMs", longestLostMs); put("arrivedPerMille", arrivedPerMille); put("storageMbDropped", storageMbDropped); put("mbWritten", mbWritten)
        put("marauderOn", marauderOn); put("marauderVersion", marauderVersion); put("marauderDrops", marauderDrops); put("marauderSeconds", marauderSeconds)
        put("networksHeard", networksHeard); put("gpsOn", gpsOn); put("gpsFixes", gpsFixes); put("gpsLongestWait", gpsLongestWait)
        put("screenOffSeconds", screenOffSeconds); put("sleptSeconds", sleptSeconds); put("batteryStart", batteryStart); put("batteryNow", batteryNow)
        put("charged", charged); put("tempStartC", tempStartC); put("tempMaxC", tempMaxC)
        put("events", JSONArray().apply { events.forEach { put(JSONObject().put("second", it.second).put("what", it.what)) } })
    }.toString()

    companion object {
        /** Null when it can't be read. */
        fun fromJson(text: String): Journal? = runCatching {
            val o = JSONObject(text)
            val e = o.optJSONArray("events") ?: JSONArray()
            Journal(
                o.getString("id"), o.getString("test"), o.getLong("startedMs"), o.optString("phone"), o.optString("android"), o.optString("app"),
                Ended.valueOf(o.getString("ended")), o.optString("why"), o.optInt("seconds"), o.optString("board"), o.optString("firmware"),
                o.optBoolean("hackrfOn"), o.optInt("hackrfDrops"), if (o.has("lostTimes")) o.getInt("lostTimes") else null, o.optInt("longestLostMs"),
                o.optInt("arrivedPerMille", 1000), o.optInt("storageMbDropped"), o.optInt("mbWritten"), o.optBoolean("marauderOn"), o.optString("marauderVersion"),
                o.optInt("marauderDrops"), o.optInt("marauderSeconds"), o.optInt("networksHeard"), o.optBoolean("gpsOn"), o.optInt("gpsFixes"), o.optInt("gpsLongestWait"),
                o.optInt("screenOffSeconds"), o.optInt("sleptSeconds"), o.optInt("batteryStart", -1), o.optInt("batteryNow", -1), o.optBoolean("charged"),
                o.optDouble("tempStartC", 0.0), o.optDouble("tempMaxC", 0.0),
                (0 until e.length()).map { e.getJSONObject(it).let { x -> Event(x.getInt("second"), x.getString("what")) } },
            )
        }.getOrNull()
    }
}

enum class Result { PASS, FAIL, UNFAIR }
/** [reasons]: whole sentences. UNFAIR: the test wasn't run the way it has to be, so it says nothing about the phone. */
data class Verdict(val result: Result, val reasons: List<String>)

/** The pass marks from the plan. A: nothing lost. B: still recording at the end, at most one short gap in every 10 minutes. C: the same, and neither radio dropped off. */
fun judge(j: Journal): Verdict {
    val t = TestKind.of(j.test) ?: return Verdict(Result.UNFAIR, listOf("This test isn't known to this version of the app."))
    val bad = ArrayList<String>()
    val length = t.minutes * 60
    when (j.ended) {
        Ended.RUNNING -> return Verdict(Result.UNFAIR, listOf("The test is still running."))
        Ended.STOPPED -> return Verdict(Result.UNFAIR, listOf("You stopped it after ${minutes(j.seconds)}."))
        Ended.KILLED -> bad += "Android stopped the app after ${minutes(j.seconds)}." + if (j.why.isEmpty()) "" else " ${j.why}"
        // A phone that is short of room says nothing about whether it keeps up
        Ended.FAILED -> if (j.seconds < 1 || j.why == PHONE_FULL) return Verdict(Result.UNFAIR, listOf(j.why.ifEmpty { "It didn't start." })) else bad += j.why.ifEmpty { "It ended after ${minutes(j.seconds)}." }
        Ended.DONE -> if (!j.hackrfOn) bad += "The HackRF wasn't recording at the end."
    }
    if (j.hackrfDrops > 0) bad += "The HackRF dropped off ${times(j.hackrfDrops)}."
    if (t.marauder) {
        if (j.marauderVersion.isEmpty() && j.marauderSeconds == 0) return Verdict(if (bad.isEmpty()) Result.UNFAIR else Result.FAIL, bad + "The Marauder never answered.")
        if (j.marauderDrops > 0) bad += "The Marauder dropped off ${times(j.marauderDrops)}."
        if (j.marauderSeconds < j.seconds * 95 / 100) bad += "The Marauder only listened for ${minutes(j.marauderSeconds)} of ${minutes(j.seconds)}."
        if (j.ended == Ended.DONE && !j.marauderOn) bad += "The Marauder wasn't listening at the end."
    }
    val allowed = if (t == TestKind.A) 0 else maxOf(1, j.seconds / 600)
    val lost = j.lostTimes
    if (lost != null && lost > allowed) bad += "Samples were lost ${times(lost)}." + if (allowed > 0) " Up to $allowed is fine." else ""
    if (j.longestLostMs > 1000) bad += "The longest gap was ${"%.1f".format(java.util.Locale.US, j.longestLostMs / 1000.0)} seconds."
    if (j.arrivedPerMille < 995) bad += "Only ${"%.1f".format(java.util.Locale.US, j.arrivedPerMille / 10.0)}% of the samples arrived."
    if (j.storageMbDropped > 0) bad += "The phone's storage was too slow for ${j.storageMbDropped} MB."
    if (j.sleptSeconds > 5) bad += "The phone went to sleep for ${j.sleptSeconds} seconds."
    if (bad.isNotEmpty()) return Verdict(Result.FAIL, bad)
    if (t.screenOff && j.screenOffSeconds < length * 9 / 10) return Verdict(Result.UNFAIR, listOf("The screen was on for ${minutes(maxOf(0, j.seconds - j.screenOffSeconds))}. Run it again with the screen off."))
    return Verdict(Result.PASS, emptyList())
}

internal fun minutes(s: Int) = if (s < 60) "$s second${if (s == 1) "" else "s"}" else (s / 60).let { "$it minute${if (it == 1) "" else "s"}" }
internal fun times(n: Int) = if (n == 1) "once" else if (n == 2) "twice" else "$n times"
