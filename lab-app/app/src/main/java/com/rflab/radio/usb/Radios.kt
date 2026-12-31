package com.rflab.radio.usb

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import com.rflab.radio.core.IqRadio
import com.rflab.radio.core.ListeningBoard
import com.rflab.radio.marauder.Marauder

/** What something on USB is. [label] is its name for people; [usable]: this version of the app can listen with it. */
enum class Kind(val label: String, val usable: Boolean = false) {
    HACKRF("HackRF", true),
    /** A guess from the serial chip: the board itself has to confirm it. */
    MARAUDER("Marauder board", true),
    SONOFF("Sonoff Zigbee stick"),
    FLIPPER("Flipper Zero"),
    UBERTOOTH("Ubertooth"),
    NRF_LISTENER("nRF52840 listener"),
    NRF_LOADER("nRF52840 waiting to be loaded"),
    SERIAL_UNKNOWN("Unknown serial device"),
    OTHER("Other USB device"),
}

private val SONOFF_NAME = Regex("ITead|Sonoff|Zigbee", RegexOption.IGNORE_CASE)
private val PLAIN_CP210X = Regex("Silicon ?Lab|CP210\\d", RegexOption.IGNORE_CASE)

fun kindOf(vid: Int, pid: Int, product: String?, manufacturer: String?): Kind {
    val names = listOfNotNull(product, manufacturer).filter { it.isNotBlank() }
    fun named(r: Regex) = names.any { r.containsMatchIn(it) }
    return when (vid) {
        0x1d50 -> when (pid) {
            0x6089 -> Kind.HACKRF
            0x6000, 0x6002 -> Kind.UBERTOOTH
            else -> Kind.OTHER
        }
        0x1915 -> when (pid) {
            0x154b -> Kind.NRF_LISTENER
            0x521f -> Kind.NRF_LOADER
            else -> Kind.OTHER
        }
        0x0483 -> if (pid != 0x5740) Kind.OTHER
            else if (product?.contains("Flipper", ignoreCase = true) == true) Kind.FLIPPER else Kind.SERIAL_UNKNOWN
        0x10c4 -> when {
            pid != 0xea60 -> Kind.SERIAL_UNKNOWN
            named(SONOFF_NAME) -> Kind.SONOFF
            names.isEmpty() || named(PLAIN_CP210X) -> Kind.MARAUDER
            else -> Kind.SERIAL_UNKNOWN
        }
        // other common serial chips: CH340, CH9102, FTDI
        0x1a86, 0x0403 -> if (named(SONOFF_NAME)) Kind.SONOFF else Kind.SERIAL_UNKNOWN
        else -> Kind.OTHER
    }
}

/** [serial] is "" when it isn't known, which it isn't before permission. */
data class Plugged(val kind: Kind, val device: UsbDevice, val hasPermission: Boolean, val serial: String)

class Radios(context: Context) {
    private val context = context.applicationContext
    private val usb = this.context.getSystemService(Context.USB_SERVICE) as UsbManager

    fun list(): List<Plugged> = usb.deviceList.values.sortedBy { it.deviceName }.map { d ->
        val allowed = usb.hasPermission(d)
        Plugged(kind(d), d, allowed, serial(d))
    }

    /** Shows the permission dialog. The answer arrives as a broadcast of [ACTION_PERMISSION] to this app only. */
    fun ask(device: UsbDevice) {
        val intent = Intent(ACTION_PERMISSION).setPackage(context.packageName)
        // Mutable, because the system adds the device and the answer to it. Allowed since the intent names the package.
        val mutable = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
        usb.requestPermission(device, PendingIntent.getBroadcast(context, device.deviceId, intent, mutable or PendingIntent.FLAG_UPDATE_CURRENT))
    }

    /** Null without permission, or when it can't be opened. The radio's run() closes the connection. */
    fun openHackRf(device: UsbDevice): IqRadio? {
        if (kind(device) != Kind.HACKRF) return null
        return open(device, serialPort = false)?.let { HackRf(it, serial(device)) }
    }

    /** Null without permission, or when it can't be opened. The board's run() closes the connection. */
    fun openMarauder(device: UsbDevice): ListeningBoard? {
        if (kind(device) != Kind.MARAUDER) return null
        return open(device, serialPort = true)?.let { Marauder(it) }
    }

    private fun open(device: UsbDevice, serialPort: Boolean): UsbLink? = runCatching {
        if (!usb.hasPermission(device)) null
        else usb.openDevice(device)?.let { AndroidUsbLink(it, device, serialPort) }
    }.getOrNull()

    // Reading these can throw SecurityException without permission.
    private fun kind(d: UsbDevice) = kindOf(d.vendorId, d.productId,
        runCatching { d.productName }.getOrNull(), runCatching { d.manufacturerName }.getOrNull())

    private fun serial(d: UsbDevice): String = runCatching { d.serialNumber }.getOrNull().orEmpty()

    companion object {
        const val ACTION_PERMISSION = "com.rflab.radio.USB_PERMISSION"
    }
}
