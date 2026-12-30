package com.rflab.radio.usb

class FakeTicker : Ticker {
    var ms = 0L
    override fun nanos() = ms * 1_000_000
    override fun sleep(ms: Long) { this.ms += ms }
}

data class Ctl(val type: Int, val request: Int, val value: Int, val index: Int, val data: List<Int>?)

/** A pretend device. Waiting for something that doesn't come moves [ticker] on. */
class FakeLink(val ticker: FakeTicker = FakeTicker()) : UsbLink {
    val controls = ArrayList<Ctl>()
    val written = StringBuilder()
    var claimable = true
    var unplugged = false
    var closed = false
    var readsStarted: Pair<Int, Int>? = null
    var readsStopped = false
    var bulkWrites = 0
    /** Answers a control request, or null for the usual success. */
    var answer: (Ctl, ByteArray?) -> Int? = { _, _ -> null }
    var read: (ByteArray) -> Int = { UsbLink.NOTHING }
    var serialIn: () -> ByteArray? = { null }
    var onCommand: (String) -> Unit = {}
    override val interfaceNumber = 0

    override fun claim() = claimable

    override fun control(requestType: Int, request: Int, value: Int, index: Int, data: ByteArray?, length: Int, timeoutMs: Int): Int {
        val c = Ctl(requestType, request, value, index, if (requestType and 0x80 == 0) data?.map { it.toInt() and 0xff } else null)
        controls.add(c)
        if (unplugged) return -1
        answer(c, data)?.let { return it }
        if (requestType == 0xC0 && (request == 19 || request == 20)) data!![0] = 1
        return length
    }

    override fun startReads(count: Int, size: Int): Boolean { readsStarted = count to size; return true }

    override fun awaitRead(into: ByteArray, timeoutMs: Long): Int {
        if (unplugged) return UsbLink.ERROR
        val n = read(into)
        ticker.ms += if (n == UsbLink.NOTHING) timeoutMs else 16
        return n
    }

    override fun stopReads() { readsStopped = true }

    override fun bulkRead(into: ByteArray, timeoutMs: Int): Int {
        if (unplugged) return -1
        val d = serialIn()
        if (d == null) { ticker.ms += timeoutMs; return -1 }
        ticker.ms += 10
        d.copyInto(into)
        return d.size
    }

    override fun bulkWrite(data: ByteArray, offset: Int, length: Int, timeoutMs: Int): Int {
        bulkWrites++
        if (unplugged) return -1
        val s = String(data, offset, length, Charsets.US_ASCII)
        written.append(s)
        onCommand(s.trim())
        return length
    }

    override fun close() { closed = true }
}
