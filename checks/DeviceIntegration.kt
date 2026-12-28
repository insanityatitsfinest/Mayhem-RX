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
    sensorChecks()
    check(publishedSensors.map { it.num }.toSet().size == 14)
    val meter = BitBuffer()
    "aad391d3914716080091620000f7a2".forEach { c -> for (i in 3 downTo 0) meter.addBit((c.digitToInt(16) shr i) and 1) }
    val baylan = publishedSensors.single { it.num == 399 }
    val frames = mutableListOf<R433Data>()
    check(baylan.decode(baylan,meter,DecodeCtx { frames.add(it) }) == 1)
    check(frames.single()["model"] == "Baylan-UM1")
    println("Devices checks passed")
}

private fun sensorChecks() {
    fun raw(s: String) = s.chunked(2).joinToString("") { it.toInt(16).toString(2).padStart(8,'0') }
    fun little(s: String) = raw(s).chunked(8).joinToString("") { it.reversed() }
    fun man(s: String) = s.map { if (it == '1') "10" else "01" }.joinToString("")
    fun run(num: Int, rows: List<String>): R433Data? {
        val d = extraSensors.single { it.num == num }
        val bits = BitBuffer()
        rows.forEachIndexed { i, row ->
            if (i != 0) bits.addRow()
            row.forEach { bits.addBit(it-'0') }
        }
        var out: R433Data? = null
        val status = d.decode(d,bits,DecodeCtx { out = it })
        check((status > 0) == (out != null))
        return out
    }
    fun verify(num: Int, rows: List<String>, field: String, value: Any, flip: Int) {
        check(run(num,rows)?.get(field) == value) { "Failed $num $field" }
        check(run(num,rows.map { it.replaceRange(flip,flip+1,if (it[flip]=='1') "0" else "1") }) == null)
        if (rows.size > 1) check(run(num,rows.take(1)) == null)
        check(run(num,rows.map { it.take(14) }) == null)
    }
    verify(2101,listOf(raw("aa2dd435010203040506234a974e")),"wetness",35,60)
    verify(2102,listOf(raw("aa2dd454010203000001f40000000000000000002a79")),"distance_mm",500,80)
    verify(2103,listOf(raw("aaaa2dd4c908310000abbf")),"heating","ON",46)
    verify(2104,listOf("f0500102030fce2d032038400506079867","f0510102030fce2d032038400506071be4")
        .map { raw(it).map { c -> if (c=='0') '1' else '0' }.joinToString("") },"temperature_C",-5.0,66)
    verify(2105,List(4) { man(little("550102030400000000000020032d")) },"temperature_F",80.0,65)
    val room = "1" + little("aa0a150104cd0037027e").map { if (it=='0') "01" else "001" }.joinToString("")
    verify(2106,List(2) { room },"humidity",55,70)
    fun water(s: String) = listOf(raw("9999")+man(raw(s)))
    verify(2107,water("464c15006001020746303c00700000007400000003042d77"),"setpoint_C",60,130)
    verify(2107,water("464c2900600102084509000061020000640200006f0200007302000065020000000000000000000003045e77"),"temperature_C",51.2,100)
    verify(2107,water("464c2d00600102084509000061020000640200006f020000730200006502000000000000000000000000000003045e77"),"fan",1,100)
    println("Seven sensor decoders passed")
}
