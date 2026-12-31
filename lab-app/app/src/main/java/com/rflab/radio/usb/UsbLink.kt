package com.rflab.radio.usb

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbRequest
import java.nio.ByteBuffer
import java.util.concurrent.TimeoutException

/** What the drivers need from a USB device, so they can be tested on a PC with a fake. Used from one thread. */
interface UsbLink {
    /** Takes the first interface. False when it can't be had, which usually means another app has it. */
    fun claim(): Boolean
    /** The number of the claimed interface. */
    val interfaceNumber: Int
    fun control(requestType: Int, request: Int, value: Int, index: Int, data: ByteArray?, length: Int, timeoutMs: Int): Int
    /** Puts [count] reads of [size] bytes in flight. False (with nothing left in flight) when that isn't possible. */
    fun startReads(count: Int, size: Int): Boolean
    /** Waits for one read, copies it into [into] and queues it again. Returns its length, or [NOTHING] or [ERROR]. */
    fun awaitRead(into: ByteArray, timeoutMs: Long): Int
    /** Cancels and reaps every read in flight. Safe to call more than once. */
    fun stopReads()
    /** One serial read. Negative or 0 when nothing came, and also when the device is gone. */
    fun bulkRead(into: ByteArray, timeoutMs: Int): Int
    /** One serial write. Returns how much went out, negative on failure. */
    fun bulkWrite(data: ByteArray, offset: Int, length: Int, timeoutMs: Int): Int
    fun close()

    companion object {
        /** No read finished in time. */
        const val NOTHING = -1
        /** The wait itself failed. */
        const val ERROR = -2
    }
}

/** A standard GET_STATUS: fails once the device has been pulled out. */
fun UsbLink.present(): Boolean = control(0x80, 0, 0, 0, ByteArray(2), 2, 300) == 2

/** Time, so tests don't have to wait for it. */
interface Ticker {
    fun nanos(): Long
    fun sleep(ms: Long)

    object System : Ticker {
        override fun nanos() = java.lang.System.nanoTime()
        override fun sleep(ms: Long) = Thread.sleep(ms)
    }
}

/** [serialPort]: also look for a bulk-OUT endpoint to write to. Without it (the HackRF) nothing can ever be written in bulk. */
class AndroidUsbLink(
    private val conn: UsbDeviceConnection,
    private val device: UsbDevice,
    private val serialPort: Boolean,
) : UsbLink {
    private var intf: UsbInterface? = null
    private var epIn: UsbEndpoint? = null
    private var epOut: UsbEndpoint? = null
    private var buffers: Array<ByteBuffer> = emptyArray()
    private var reads: Array<UsbRequest?> = emptyArray()
    private var closed = false
    override var interfaceNumber = 0
        private set

    override fun claim(): Boolean {
        if (device.interfaceCount == 0) return false
        val i = device.getInterface(0)
        if (!conn.claimInterface(i, true)) return false
        intf = i
        interfaceNumber = i.id
        for (n in 0 until i.endpointCount) {
            val ep = i.getEndpoint(n)
            if (ep.type != UsbConstants.USB_ENDPOINT_XFER_BULK) continue
            if (ep.direction == UsbConstants.USB_DIR_IN) {
                if (epIn == null) epIn = ep
            } else if (serialPort && epOut == null) epOut = ep
        }
        return epIn != null && (!serialPort || epOut != null)
    }

    override fun control(requestType: Int, request: Int, value: Int, index: Int, data: ByteArray?, length: Int, timeoutMs: Int) =
        conn.controlTransfer(requestType, request, value, index, data, length, timeoutMs)

    override fun startReads(count: Int, size: Int): Boolean {
        val ep = epIn ?: return false
        stopReads()
        buffers = Array(count) { ByteBuffer.allocateDirect(size) }
        reads = arrayOfNulls(count)
        for (i in 0 until count) {
            reads[i] = newRead(ep, i)
            if (reads[i] == null) { stopReads(); return false }
        }
        return true
    }

    private fun newRead(ep: UsbEndpoint, i: Int): UsbRequest? {
        val r = UsbRequest()
        if (!r.initialize(conn, ep)) return null
        r.clientData = i
        buffers[i].clear()
        if (r.queue(buffers[i])) return r
        r.close()   // it never went out, so closing is safe
        return null
    }

    override fun awaitRead(into: ByteArray, timeoutMs: Long): Int {
        val r = try {
            conn.requestWait(timeoutMs)
        } catch (e: TimeoutException) {
            return UsbLink.NOTHING
        } ?: return UsbLink.ERROR
        val i = r.clientData as? Int ?: return UsbLink.NOTHING
        if (reads.getOrNull(i) !== r) return UsbLink.NOTHING
        val b = buffers[i]
        val n = minOf(b.position(), into.size)
        b.rewind()
        b.get(into, 0, n)
        b.clear()
        if (!runCatching { r.queue(b) }.getOrDefault(false)) {
            runCatching { r.close() }
            reads[i] = epIn?.let { runCatching { newRead(it, i) }.getOrNull() }
        }
        return n
    }

    override fun stopReads() {
        UsbRequests.drainAndClose(conn, reads.filterNotNull())
        reads = emptyArray()
    }

    override fun bulkRead(into: ByteArray, timeoutMs: Int): Int =
        epIn?.let { conn.bulkTransfer(it, into, into.size, timeoutMs) } ?: -1

    override fun bulkWrite(data: ByteArray, offset: Int, length: Int, timeoutMs: Int): Int =
        epOut?.let { conn.bulkTransfer(it, data, offset, length, timeoutMs) } ?: -1

    override fun close() {
        if (closed) return
        closed = true
        runCatching { stopReads() }
        intf?.let { runCatching { conn.releaseInterface(it) } }
        runCatching { conn.close() }
    }
}
