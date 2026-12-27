// SPDX-License-Identifier: GPL-2.0-or-later
// Kotlin adaptations of merbanan/rtl_433 src/devices/*.c (2026)
// fineoffset_wn35, Christian W. Zuckschwerdt and Hans Niekus
// ecowitt_lds01, the rtl_433 authors
// heatmiser_prtw and kingheight_5107, Benjamin Larsson
// baldr_hcs706, Ke Wu. forever_young_rth11, dktzde. atlantic_hp270, WaterPAC contributors.
package com.rocketgod.mayhem.core.r433

internal val extraSensors = listOf(
    RDevice(2101, "Fine Offset WN35", Mod.FSK_PCM, 58.0, 58.0, 2500.0,
        what = "Weather sensor, leaf wetness", decode = ::gardenSensor),
    RDevice(2102, "Ecowitt LDS01", Mod.FSK_PCM, 58.0, 58.0, 2000.0,
        bands = listOf(868350000L), what = "Laser distance and snow depth", decode = ::gardenSensor),
    RDevice(2103, "Heatmiser PRT-W", Mod.FSK_PCM, 208.0, 208.0, 5000.0,
        bands = listOf(869010000L), what = "Heating zone thermostat", decode = ::thermostat),
    RDevice(2104, "King Height 5107WIFI", Mod.FSK_PWM, 240.0, 600.0, 2400.0, gapLimit = 800.0,
        bands = listOf(868340000L), what = "Weather station", decode = ::outdoor),
    RDevice(2105, "Baldr HCS706", Mod.OOK_PCM, 305.0, 305.0, 1100.0, gapLimit = 700.0,
        bands = listOf(433920000L), what = "Pool thermometer", decode = ::pool),
    RDevice(2106, "Forever Young RTH11", Mod.FSK_PCM, 416.0, 416.0, 4000.0, gapLimit = 2000.0,
        bands = listOf(433920000L), what = "Temperature and humidity", decode = ::room),
    RDevice(2107, "Atlantic HP 270 CH", Mod.FSK_PCM, 104.0, 104.0, 2000.0,
        bands = listOf(868260000L), what = "Heat pump water heater", decode = ::heater)
)

private fun UBytes.pairAt(i: Int) = this[i] * 256 + this[i+1]
private fun signed12(n: Int) = ((n and 4095) xor 2048) - 2048
private fun DecodeCtx.publish(d: R433Data): Int { emit(d); return 1 }
private val gardenSync = UBytes.of(0xaa, 0x2d, 0xd4)
private fun gardenSensor(dev: RDevice, bits: BitBuffer, ctx: DecodeCtx): Int {
    val leaf = dev.num == 2101
    val size = if (leaf) 11 else 19
    if (bits.numRows != 1) return DECODE_ABORT_LENGTH
    val start = bits.search(0, 0, gardenSync, 24) + 24
    if (start + size * 8 > bits.bitsPerRow[0]) return DECODE_ABORT_LENGTH
    val b = UBytes(size)
    bits.extractBytes(0, start, b, size * 8)
    if (b[0] != (if (leaf) 0x35 else 0x54)) return DECODE_ABORT_EARLY
    if (crc8(b, size-2, 0x31, 0) != b[size-2] || addBytes(b, size-1) != b[size-1]) return DECODE_FAIL_MIC
    val id = b.pairAt(1) * 256 + b[3]
    if (!leaf) return ctx.publish(data("model" to "Ecowitt-LDS01", "id" to id,
        "distance_mm" to b.pairAt(6), "flags" to b.pairAt(4), "mic" to "CRC"))
    if (b[7] > 100) return DECODE_FAIL_SANITY
    return ctx.publish(data("model" to "Fineoffset-WN35", "id" to id, "wetness" to b[7],
        "battery_mV" to b[8]*20, "ad_raw" to b.pairAt(5), "mic" to "CRC"))
}

private fun thermostat(dev: RDevice, bits: BitBuffer, ctx: DecodeCtx): Int {
    if (bits.numRows != 1) return DECODE_ABORT_EARLY
    val start = bits.search(0, 0, UBytes.of(170,170,45,212,201), 40) + 32
    if (start + 56 > bits.bitsPerRow[0]) return DECODE_ABORT_LENGTH
    val b = UBytes(7)
    bits.extractBytes(0, start, b, 56)
    if (crc16lsb(b, 7, 0xa001, 0xffff) != 0) return DECODE_FAIL_MIC
    val mode = b[2] shr 4
    if (mode !in 2..3) return DECODE_FAIL_SANITY
    return ctx.publish(data("model" to "Heatmiser-PRTW", "id" to b[1], "zone" to (b[2] and 15),
        "heating" to (if (mode == 3) "ON" else "OFF"), "mic" to "CRC"))
}

private fun outdoor(dev: RDevice, bits: BitBuffer, ctx: DecodeCtx): Int {
    bits.invert()
    val seen = HashSet<List<Int>>()
    var result = DECODE_ABORT_EARLY
    for (r in 0 until bits.numRows) {
        if (bits.bitsPerRow[r] < 136) continue
        val pos = bits.search(r, 0, UBytes.of(240,80), 13)
        if (pos + 136 > bits.bitsPerRow[r]) continue
        val b = UBytes(17)
        bits.extractBytes(r, pos, b, 136)
        val x = xorBytes(b, 15)
        val check = (x xor (x shl 1) xor (x shl 7) xor 45) and 255
        if (b[15] != check || b[16] != (check xor 255)) {
            result = DECODE_FAIL_MIC
            continue
        }
        b[1] = b[1] and 248
        if (seen.add(List(15) { b[it] })) continue
        if (b[7] > 100) return DECODE_FAIL_SANITY
        return ctx.publish(data("model" to "KingHeight-5107", "id" to (b.pairAt(2)*256+b[4]),
            "temperature_C" to signed12(b.pairAt(5))/10.0, "humidity" to b[7],
            "wind_avg_m_s" to (b.pairAt(8) shr 4)/10.0, "wind_max_m_s" to (b.pairAt(9) and 4095)/10.0,
            "wind_dir_deg" to (b[11] shr 4)*22.5, "rain_mm" to (b.pairAt(11) and 4095)*0.35,
            "mic" to "Checksum + repeat"))
    }
    return result
}

private fun pool(dev: RDevice, bits: BitBuffer, ctx: DecodeCtx): Int {
    val r = bits.findRepeatedRow(4, 224)
    if (r < 0 || bits.bitsPerRow[r] > 250) return DECODE_ABORT_LENGTH
    var result = DECODE_ABORT_EARLY
    for (start in 0..minOf(4, bits.bitsPerRow[r]-224)) {
        val packet = BitBuffer()
        bits.manchesterDecode(r, start, packet, 112)
        if (packet.bitsPerRow[0] != 112) continue
        packet.invert()
        val b = packet.bb[0]
        reflectBytes(b, 14)
        if (b[0] != 85) continue
        if (addBytes(b, 12, 1) != b[13]) { result = DECODE_FAIL_MIC; continue }
        val id = (4 downTo 1).fold(0L) { n, i -> n*256 + b[i] }
        return ctx.publish(data("model" to "Baldr-HCS706", "id" to id,
            "temperature_F" to ((b[12] and 15)*256 + b[11])/10.0,
            "battery_ok" to (1 - ((b[5] shr 1) and 1)), "mic" to "Checksum"))
    }
    return result
}

private fun room(dev: RDevice, bits: BitBuffer, ctx: DecodeCtx): Int {
    val r = bits.findRepeatedRow(2, 161)
    if (r < 0 || bits.bitsPerRow[r] > 260) return DECODE_ABORT_LENGTH
    val len = bits.bitsPerRow[r]
    var pos = bits.search(r, 0, UBytes.of(165,41,74,82), 31) + 1
    val row = bits.bb[r]
    val b = UBytes(10)
    for (i in 0 until 80) {
        if (pos+1 >= len || bitAt(row,pos++) != 0) return DECODE_ABORT_LENGTH
        if (bitAt(row,pos++) == 0) {
            if (pos >= len || bitAt(row,pos++) != 1) return DECODE_ABORT_EARLY
            b[i/8] = b[i/8] or (1 shl (i%8))
        }
    }
    if (b[0] != 170) return DECODE_ABORT_EARLY
    if ((crc8(b,7,89,0,2) xor 228) != b[9]) return DECODE_FAIL_MIC
    val t = signed12(b[6]*256+b[5])
    val humidity = b[7] and 127
    if (t !in -400..800 || humidity > 100) return DECODE_FAIL_SANITY
    return ctx.publish(data("model" to "ForeverYoung-RTH11", "id" to b.pairAt(3),
        "temperature_C" to t/10.0, "humidity" to humidity, "counter" to b[8],
        "battery_ok" to (if (t < 0) null else 1-(b[6] shr 7)), "mic" to "CRC"))
}

private fun heater(dev: RDevice, bits: BitBuffer, ctx: DecodeCtx): Int {
    if (bits.numRows != 1) return DECODE_ABORT_EARLY
    val start = bits.search(0, 0, UBytes.of(153,153,101,105,101,165), 48) + 16
    val available = (bits.bitsPerRow[0]-start)/2
    if (available < 192) return DECODE_ABORT_LENGTH
    val packet = BitBuffer()
    bits.manchesterDecode(0, start, packet, minOf(384,available))
    packet.invert()
    val b = packet.bb[0]
    val n = b[2]+3
    if ((n != 24 && n != 44 && n != 48) || packet.bitsPerRow[0] < n*8) return DECODE_ABORT_LENGTH
    if (b[3] != 0 || b[4] != 96 || b[n-1] != 119) return DECODE_ABORT_EARLY
    if (xorBytes(b,n-4,3) != 0) return DECODE_FAIL_MIC
    val src = b.pairAt(5)
    val dst = b.pairAt(n-4)
    if (src == 0 || dst == 0 || src == dst) return DECODE_FAIL_SANITY
    val request = n == 24
    val d = data("model" to "Atlantic-HP270CH", "id" to (if (request) dst else src),
        "type" to (if (request) "Request" else "Reply"), "mic" to "Checksum")
    if (request) {
        if (b[7] != 7 || b[8] != 70 || b[12] != 112 || b[16] != 116) return DECODE_FAIL_SANITY
        d["mode"] = when (b[9]) { 48 -> "Auto"; 56 -> "Boost"; 72 -> "Eco"; else -> "Unknown" }
        if (when (b[9]) { 48 -> b[10] in 50..62; 56 -> b[10] == 62; 72 -> b[10] in 40..55; else -> false })
            d["setpoint_C"] = b[10]
    } else {
        if (b[7] != 8 || b[8] != 69) return DECODE_FAIL_SANITY
        val tags = mapOf(97 to "inlet_temperature_C", 100 to "lower_temperature_C", 111 to "temperature_C",
            115 to "upper_temperature_C", 101 to "outlet_temperature_C")
        for (i in 12 until n-4 step 4) {
            val field = tags[b[i]] ?: continue
            val flags = b[i+3]
            if (flags > 3 || b[i+1] > 127 || b[i+2] > 127 || field in d) return DECODE_FAIL_SANITY
            d[field] = (b.pairAt(i+1) or ((flags and 1) shl 15) or ((flags and 2) shl 6)).toShort()/10.0
        }
        if (!tags.values.all { it in d }) return DECODE_FAIL_SANITY
        d["compressor"] = b[9] and 1
        d["fan"] = (b[9] shr 3) and 1
    }
    return ctx.publish(d)
}
