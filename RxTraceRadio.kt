package com.rocketgod.mayhem.core.pager

import com.rocketgod.mayhem.core.SdrEngine
import com.rocketgod.mayhem.core.Apps

object RxTraceRadio {
    fun single(page: PagerPage, rate: Int) =
        capture("single", SdrEngine.freqHz.value - Apps.pagerShift(), SdrEngine.currentRate(), page, null, rate.toDouble())

    fun capture(mode: String, hz: Long, rate: Int, page: PagerPage, power: Double?, outRate: Double) {
        if (!PagerTrace.enabled) return
        val settings = with(SdrEngine) {
            "centerHz=${freqHz.value} lna=${radioLna.value} vga=${radioVga.value} amp=${radioAmp.value} " +
                "ppm=${ppm.value} agc=${agc.value} extraBaud=${PagerBands.extra} levelDb=${levelDb.value} channelDbfs=${power ?: "unavailable"} discriminatorHz=$outRate"
        }
        if (mode == "multi") PagerClip.trigger(hz,page,settings)
        PagerTrace.add(mode, hz, rate, page, settings)
    }
}
