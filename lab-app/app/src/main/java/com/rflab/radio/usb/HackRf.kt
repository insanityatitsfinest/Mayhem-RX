// The receive part of Mayhem's HackRfOne.kt (GPL-3.0, by RocketGod), which follows libhackrf's host/libhackrf/src/hackrf.c.
package com.rflab.radio.usb

import com.rflab.radio.core.BoardInfo
import com.rflab.radio.core.End
import com.rflab.radio.core.IqListener
import com.rflab.radio.core.IqRadio
import com.rflab.radio.core.RadioConfig
import java.util.concurrent.atomic.AtomicBoolean

/** The board's own counters (GET_M0_STATE), as much of them as is used. [longestBytes] is in bytes. */
internal data class M0State(val shortfalls: Long, val longestBytes: Long)

/** 40 bytes: u16 requested_mode, u16 request_flag, then little-endian u32s. Null when the answer isn't all there. */
internal fun parseM0State(data: ByteArray, length: Int): M0State? {
    if (length < 40 || data.size < 40) return null
    fun u32(at: Int) = (0..3).fold(0L) { v, i -> v or ((data[at + i].toLong() and 0xff) shl (8 * i)) }
    return M0State(shortfalls = u32(16), longestBytes = u32(20))
}

/** Receive only. One object for every run; [link] is closed when the run ends. */
class HackRf internal constructor(private val link: UsbLink, private val serial: String, private val ticker: Ticker) : IqRadio {
    constructor(conn: UsbLink, serial: String) : this(conn, serial, Ticker.System)

    @Volatile private var stopping = false
    private val used = AtomicBoolean()

    override fun stop() { stopping = true }

    override fun run(config: RadioConfig, listener: IqListener): End {
        if (!used.compareAndSet(false, true)) return End.Refused("This HackRF connection was already used.")
        var claimed = false
        try {
            if (stopping) return End.Stopped
            if (!link.claim()) {
                return if (link.present()) End.Refused("Another app is using the HackRF. Close that app and try again.")
                else End.Gone("The HackRF was unplugged.")
            }
            claimed = true
            return receive(config, listener)
        } catch (e: Exception) {
            return if (stopping) End.Stopped else End.Gone("The HackRF stopped: ${e.message}")
        } finally {
            if (claimed) {
                runCatching { link.stopReads() }
                runCatching { setReceiving(false) }
                runCatching { ampOff() }
                runCatching { antennaPowerOff() }
            }
            runCatching { link.close() }
        }
    }

    private fun receive(config: RadioConfig, listener: IqListener): End {
        val boardName = boardName()
        val firmware = firmware()
        if (!bringUp(config)) return End.Gone("The HackRF didn't take its settings. Unplug it and plug it back in.")
        if (stopping) return End.Stopped

        val base = m0State()   // null: firmware too old to count
        val count = if (config.rateHz >= 10_000_000) 32 else if (config.rateHz >= 1_500_000) 16 else 12
        val size = if (config.rateHz >= 1_500_000) 65536 else 16384
        val buf = ByteArray(size)
        listener.onStart(BoardInfo(boardName, serial, firmware), config)
        if (!link.startReads(count, size)) return End.Gone("The phone couldn't start reading from the HackRF.")

        var lastData = ticker.nanos()
        var lastCount = lastData
        var errors = 0
        // Nothing is read while the radio settles, so the board's longest stretch is the one from before the first read.
        // It is over once data arrives, and is remembered then so it isn't reported as a loss.
        var startLongest: Long? = null
        while (!stopping) {
            val n = link.awaitRead(buf, 100)
            val now = ticker.nanos()
            if (n > 0) {
                errors = 0
                lastData = now
                if (base != null && startLongest == null) startLongest = m0State()?.longestBytes
                listener.onIq(buf, n, now)
            } else {
                if (n == UsbLink.ERROR) {
                    if (++errors >= 5) return if (stopping) End.Stopped else End.Gone("The HackRF was unplugged.")
                    ticker.sleep(20)
                } else if (n == 0) ticker.sleep(5)
                if (ticker.nanos() - lastData >= SILENCE_NANOS) return End.Gone("No data came from the HackRF for 3 seconds.")
            }
            if (base != null && ticker.nanos() - lastCount >= COUNT_NANOS) {
                lastCount = ticker.nanos()
                m0State()?.let {
                    val times = (it.shortfalls - base.shortfalls) and 0xffffffffL
                    // The board keeps only its longest ever: 0 when no loss has been longer than the one at the start.
                    val longest = if (times > 0 && it.longestBytes > (startLongest ?: base.longestBytes)) it.longestBytes / 2 else 0
                    listener.onLosses(times.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), longest)
                }
            }
        }
        return End.Stopped
    }

    /**
     * Clean slate, configure, RECEIVE, then the cache-busting retune. A HackRF left in a stale RECEIVE, or with hardware
     * sync on, streams all zeros, so both are cleared first. The HackRF Pro drops its quarter shift when it enters RX and
     * only re-applies it for a frequency it doesn't already have cached: hence 1 MHz off and back.
     */
    private fun bringUp(c: RadioConfig): Boolean {
        if (!setReceiving(false)) return false
        ticker.sleep(100)
        out(REQ_SET_HW_SYNC_MODE, 0)   // firmware old enough to refuse this has no hardware sync to clear
        if (!antennaPowerOff()) return false
        if (!setSampleRate(c.rateHz) || !setBasebandFilter(basebandFilterFor(c.rateHz)) || !setFrequency(c.freqHz)) return false
        if (!setGains(c) || !setReceiving(true)) return false
        ticker.sleep(40)
        if (!setFrequency(c.freqHz + 1_000_000) || !setFrequency(c.freqHz)) return false
        if (!setGains(c) || !antennaPowerOff()) return false
        ticker.sleep(60)
        return true
    }

    private fun boardName(): String {
        val b = ByteArray(1)
        val id = if (link.control(IN, REQ_BOARD_ID_READ, 0, 0, b, 1, TIMEOUT) == 1) b[0].toInt() else -1
        return when (id) {
            1 -> "Jawbreaker"; 2 -> "HackRF One"; 3 -> "rad1o"; 4 -> "HackRF One r9"; 5 -> "HackRF Pro"; else -> "HackRF"
        }
    }

    private fun firmware(): String {
        val b = ByteArray(255)
        val n = link.control(IN, REQ_VERSION_STRING_READ, 0, 0, b, b.size, TIMEOUT)
        return if (n > 0) String(b, 0, minOf(n, b.size), Charsets.US_ASCII).trim { it <= ' ' } else ""
    }

    private fun m0State(): M0State? {
        val b = ByteArray(40)
        return parseM0State(b, link.control(IN, REQ_GET_M0_STATE, 0, 0, b, b.size, TIMEOUT))
    }

    private fun out(request: Int, value: Int, index: Int = 0): Boolean =
        link.control(OUT, request, value, index, null, 0, TIMEOUT) >= 0

    private fun setReceiving(on: Boolean) = out(REQ_SET_TRANSCEIVER_MODE, if (on) MODE_RECEIVE else MODE_OFF)

    // There is deliberately no way to switch either of these on.
    private fun ampOff() = out(REQ_AMP_ENABLE, 0)
    private fun antennaPowerOff() = out(REQ_ANTENNA_ENABLE, 0)

    private fun pair(request: Int, first: Int, second: Int): Boolean {
        val d = ByteArray(8)
        for (i in 0..3) { d[i] = (first shr (8 * i)).toByte(); d[4 + i] = (second shr (8 * i)).toByte() }
        return link.control(OUT, request, 0, 0, d, 8, TIMEOUT) == 8
    }

    private fun setSampleRate(hz: Int) = pair(REQ_SAMPLE_RATE_SET, hz, 1)   // {rate, divider}
    private fun setFrequency(hz: Long) = pair(REQ_SET_FREQ, (hz / 1_000_000).toInt(), (hz % 1_000_000).toInt())
    private fun setBasebandFilter(hz: Int) = out(REQ_BASEBAND_FILTER_BW_SET, hz and 0xffff, hz ushr 16)

    /** Amp off, then LNA (0..40 in steps of 8) and VGA (0..62 in steps of 2). The gains answer one byte, 0 for refused. */
    private fun setGains(c: RadioConfig): Boolean {
        fun gain(request: Int, db: Int): Boolean {
            val ack = ByteArray(1)
            return link.control(IN, request, 0, db, ack, 1, TIMEOUT) == 1 && ack[0] != 0.toByte()
        }
        return ampOff() && gain(REQ_SET_LNA_GAIN, c.lnaDb.coerceIn(0, 40) and 7.inv()) &&
            gain(REQ_SET_VGA_GAIN, c.vgaDb.coerceIn(0, 62) and 1.inv())
    }

    /** The largest of the MAX2837's filter bandwidths under the sample rate, as libhackrf picks it. */
    private fun basebandFilterFor(rateHz: Int) = BANDWIDTHS.lastOrNull { it < rateHz } ?: BANDWIDTHS[0]

    private companion object {
        const val REQ_SET_TRANSCEIVER_MODE = 1
        const val REQ_SAMPLE_RATE_SET = 6
        const val REQ_BASEBAND_FILTER_BW_SET = 7
        const val REQ_BOARD_ID_READ = 14
        const val REQ_VERSION_STRING_READ = 15
        const val REQ_SET_FREQ = 16
        const val REQ_AMP_ENABLE = 17
        const val REQ_SET_LNA_GAIN = 19
        const val REQ_SET_VGA_GAIN = 20
        const val REQ_ANTENNA_ENABLE = 23
        const val REQ_SET_HW_SYNC_MODE = 29
        const val REQ_GET_M0_STATE = 41
        const val MODE_OFF = 0
        const val MODE_RECEIVE = 1
        const val IN = 0xC0
        const val OUT = 0x40
        const val TIMEOUT = 300
        const val SILENCE_NANOS = 3_000_000_000L
        const val COUNT_NANOS = 1_000_000_000L
        val BANDWIDTHS = intArrayOf(
            1_750_000, 2_500_000, 3_500_000, 5_000_000, 5_500_000, 6_000_000, 7_000_000, 8_000_000,
            9_000_000, 10_000_000, 12_000_000, 14_000_000, 15_000_000, 20_000_000, 24_000_000, 28_000_000,
        )
    }
}
