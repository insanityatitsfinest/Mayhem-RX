package com.rflab.radio.rec

import com.rflab.radio.core.Fix
import java.io.File
import java.io.IOException
import java.security.SecureRandom
import kotlin.math.cos
import kotlin.math.hypot

/**
 * Where the finished parts of one run were made. Raw fixes stay in memory. The only thing written is one line per part, in a file in [folder],
 * which is the app's private storage. The fields are those of the dashboard's places.py. Nothing here logs or throws with a location in it.
 */
internal class Track(private val folder: File, private val nanos: () -> Long) {
    val trip: String = ByteArray(8).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
    val file = File(folder, "track-$trip.jsonl")

    private val trail = ArrayDeque<Fix>()           // oldest first
    private var newest: Fix? = null
    private val rows = LinkedHashMap<String, String>()

    @Synchronized
    fun fix(f: Fix) {
        if (nanos() - f.nanos > OLD || !(f.lat in -90.0..90.0) || !(f.lon in -180.0..180.0) || !(f.accuracyM >= 0f && f.accuracyM <= 1e7f)) return
        val g = f.copy(lat = places(f.lat, 1e6), lon = places(f.lon, 1e6), accuracyM = places(f.accuracyM.toDouble(), 10.0).toFloat())
        if (newest.let { it == null || g.nanos > it.nanos }) newest = g
        if (trail.isEmpty() || g.nanos - trail.last().nanos >= EVERY) trail.addLast(g)
        while (trail.isNotEmpty() && trail.first().nanos < g.nanos - KEPT) trail.removeFirst()
    }

    /** A finished part from [a] to [b] on the System.nanoTime clock. No fix within 30 s of it means no row. */
    @Synchronized
    fun part(key: String, a: Long, b: Long, atSeconds: Double, mhz: Double, gear: String) {
        val got = (trail + listOfNotNull(newest)).distinct().filter { it.nanos >= a - PAD && it.nanos <= b + PAD }.sortedBy { it.nanos }
        if (got.isEmpty()) return
        val mid = a + (b - a) / 2
        val best = got.minBy { Math.abs(it.nanos - mid) }
        // How far it moved from a to b: the fixes inside, and the nearest one on each side
        val after = got.filter { it.nanos > b }
        val near = got.filter { it.nanos < a }.takeLast(1) + got.filter { it.nanos in a..b } + after.take(1)
        var spots = near.map { it.lat to it.lon }.distinct()
        spots = spots.filterIndexed { i, _ -> i % maxOf(1, spots.size / 150) == 0 }
        var moved = 0.0
        for (i in spots.indices) for (j in i + 1 until spots.size) moved = maxOf(moved, meters(spots[i], spots[j]))
        if (after.isEmpty() && got.size > 1) {          // it ended after the last fix: as fast as before, it may have gone this much further
            val last = got[got.size - 1]
            val prev = got[got.size - 2]
            if (last.nanos > prev.nanos) moved += meters(last.lat to last.lon, prev.lat to prev.lon) * maxOf(0L, b - last.nanos) / (last.nanos - prev.nanos)
        }
        rows[key] = json(linkedMapOf(
            "kind" to "here", "key" to key, "lat" to best.lat, "lon" to best.lon, "acc" to places(best.accuracyM.toDouble(), 10.0),
            "moved" to places(moved, 10.0), "at" to atSeconds, "mhz" to places(mhz, 1e4), "db" to null, "gear" to gear, "ref" to "", "trip" to trip,
        ))
        save()
    }

    @Synchronized
    fun drop(key: String) {
        if (rows.remove(key) != null) save()
    }

    private fun save() {
        try {
            folder.mkdirs()
            val tmp = File(folder, ".$trip.part")
            tmp.writeText(rows.values.joinToString("") { "$it\n" })
            if (!tmp.renameTo(file)) tmp.delete()
        } catch (_: IOException) {          // a full phone: the recording matters more
        }
    }

    private fun places(v: Double, scale: Double) = Math.rint(v * scale) / scale

    private fun meters(a: Pair<Double, Double>, b: Pair<Double, Double>): Double {
        val lat = Math.toRadians((a.first + b.first) / 2)
        return 111_320 * hypot(a.first - b.first, ((a.second - b.second + 540).mod(360.0) - 180) * cos(lat))
    }

    private companion object {
        const val SECOND = 1_000_000_000L
        const val OLD = 60 * SECOND
        const val PAD = 30 * SECOND
        const val EVERY = 4 * SECOND
        const val KEPT = 12 * 3600 * SECOND
    }
}
