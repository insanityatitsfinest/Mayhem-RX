package com.rocketgod.mayhem.core.r433

// Compile the actual runner and slicers with synthetic protocols only.
object R433Registry { val all = emptyList<RDevice>() }

fun main() {
    val train = PulseData(4, 1e6, false).apply {
        numPulses = 4
        gap[0] = 100
        gap[1] = 600
        gap[2] = 200
        gap[3] = 600
    }
    var attempts = 0
    fun protocol(id: Int, result: Int, off: Boolean = false) =
        RDevice(id, "test$id", Mod.OOK_PPM, 100.0, 200.0, 500.0, disabled = off) { _, _, ctx ->
            attempts++
            if (result > 0) ctx.emit(data("model" to "test$id"))
            result
        }
    val fails = (1..20).map { protocol(it, DECODE_FAIL_MIC) }
    val rx = R433(fails)
    rx.run(false, train)
    check(attempts == 40 && rx.stats.badChecksum == 1 && rx.stats.bursts == 1)
    check(rx.stats.near.size == 20 && rx.stats.near.values.all { it == 1 })
    rx.run(true, train)
    check(rx.stats.bursts == 2 && rx.stats.fsk == 1 && rx.stats.ook == 1 && rx.stats.badChecksum == 1)
    val good = protocol(21, 1)
    for (order in listOf(fails + good, listOf(good) + fails)) {
        val mixed = R433(order)
        check(mixed.run(false, train).size == 2)
        check(mixed.stats.decoded == 2 && mixed.stats.badChecksum == 0 && mixed.stats.near.isEmpty())
    }
    val weak = R433(fails + protocol(22, 1, true))
    weak.run(false, train)
    check(weak.stats.badChecksum == 1 && weak.stats.decoded == 0)
    val noise = R433(listOf(protocol(23, DECODE_ABORT_LENGTH), protocol(24, DECODE_FAIL_MIC, true)))
    noise.run(false, train)
    check(noise.stats.badChecksum == 0 && noise.stats.bursts == 1)
    println("Devices checks passed")
}
