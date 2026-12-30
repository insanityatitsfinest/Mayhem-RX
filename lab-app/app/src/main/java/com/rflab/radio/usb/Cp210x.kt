package com.rflab.radio.usb

/**
 * The CP210x USB serial chip (Silicon Labs AN571), over a claimed [link]. 8 data bits, no parity, 1 stop bit.
 * DTR and RTS are both left released: the ESP32 boards behind this chip reset through them.
 */
class Cp210x(private val link: UsbLink) {
    /** False when the chip didn't take a setting. */
    fun open(baud: Int): Boolean {
        val rate = ByteArray(4) { (baud shr (8 * it)).toByte() }
        return set(IFC_ENABLE, 1) &&
            set(SET_MHS, MHS_RELEASE_BOTH) &&
            set(SET_LINE_CTL, LINE_8N1) &&
            set(SET_BAUDRATE, 0, rate)
    }

    fun read(into: ByteArray, timeoutMs: Int): Int = link.bulkRead(into, timeoutMs)

    fun write(data: ByteArray): Boolean {
        var at = 0
        while (at < data.size) {
            val n = link.bulkWrite(data, at, data.size - at, 500)
            if (n <= 0) return false
            at += n
        }
        return true
    }

    fun close() { set(IFC_ENABLE, 0) }

    private fun set(request: Int, value: Int, data: ByteArray? = null): Boolean {
        val length = data?.size ?: 0
        return link.control(TO_INTERFACE, request, value, link.interfaceNumber, data, length, 500).let { if (length > 0) it == length else it >= 0 }
    }

    private companion object {
        const val TO_INTERFACE = 0x41
        const val IFC_ENABLE = 0x00
        const val SET_LINE_CTL = 0x03
        const val SET_MHS = 0x07
        const val SET_BAUDRATE = 0x1E
        const val LINE_8N1 = 0x0800
        /** Both mask bits set, both line values 0. */
        const val MHS_RELEASE_BOTH = 0x0300
    }
}
