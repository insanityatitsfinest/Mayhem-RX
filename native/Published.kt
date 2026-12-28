// SPDX-License-Identifier: GPL-2.0-or-later
package com.rocketgod.mayhem.core.r433

private fun published(id: Int, description: String, vararg hz: Long): RDevice {
    val t = DoubleArray(7)
    val name = requireNotNull(RxSensors.describe(id, t))
    require(t[0].toInt() in setOf(Mod.OOK_PWM, Mod.OOK_PPM, Mod.OOK_PCM, Mod.FSK_PCM))
    return RDevice(id, name, t[0].toInt(), t[1], t[2], t[3], t[4], t[5], t[6],
        bands = hz.toList(), what = description) { _, bits, ctx ->
        val rx = RxSensors()
        val result = rx.read(id, bits.numRows, bits.bitsPerRow, bits.syncsBeforeRow, bits.bb[0].buf)
        if (result > 0) rx.frames.forEach { ctx.emit(it) }
        result
    }
}

internal val publishedSensors: List<RDevice> by lazy {
    try {
        listOf(
            published(391, "Blind remote", 433920000),
            published(399, "Water meter", 867960000),
            published(401, "Boat surf band remote", 433000000),
            published(402, "Weather station wind sensor", 434200000),
            published(405, "Tire pressure sensor"),
            published(406, "Smoke and CO detector telemetry only", 913320000),
            published(407, "Solar tire pressure sensor", 433920000),
            published(408, "Temperature probe", 915000000, 916000000),
            published(409, "Weather station, hopping channel"),
            published(410, "Weather station", 916450000),
            published(412, "Temperature and humidity sensor", 433920000),
            published(421, "Rain and temperature sensor", 433920000),
            published(423, "Tire pressure sensor", 433920000),
            published(425, "Awning remote", 433920000)
        )
    } catch (e: LinkageError) {
        // Keep the Kotlin receiver usable on platforms without a matching native ABI.
        System.err.println("Mayhem RX sensor extension unavailable: " + e.message)
        emptyList()
    }
}
