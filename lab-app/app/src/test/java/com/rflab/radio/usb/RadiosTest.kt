package com.rflab.radio.usb

import org.junit.Assert.assertEquals
import org.junit.Test

class RadiosTest {
    @Test fun kinds() {
        val sl = "Silicon Labs"
        val cases = listOf(
            kindOf(0x1d50, 0x6089, "HackRF One", "Great Scott Gadgets") to Kind.HACKRF,
            kindOf(0x10c4, 0xea60, "CP2102 USB to UART Bridge Controller", sl) to Kind.MARAUDER,
            kindOf(0x10c4, 0xea60, null, null) to Kind.MARAUDER,
            kindOf(0x10c4, 0xea60, "Sonoff Zigbee 3.0 USB Dongle Plus", "ITead") to Kind.SONOFF,
            kindOf(0x10c4, 0xea60, "CP2102N USB to UART Bridge", "ITEAD") to Kind.SONOFF,
            kindOf(0x10c4, 0xea60, "Weather station", "Acme") to Kind.SERIAL_UNKNOWN,
            kindOf(0x0483, 0x5740, "Flipper Abc", "Flipper Devices Inc.") to Kind.FLIPPER,
            kindOf(0x0483, 0x5740, "STM32 Virtual ComPort", "STMicroelectronics") to Kind.SERIAL_UNKNOWN,
            kindOf(0x1d50, 0x6000, null, null) to Kind.UBERTOOTH,
            kindOf(0x1d50, 0x6002, null, null) to Kind.UBERTOOTH,
            kindOf(0x1915, 0x154b, null, null) to Kind.NRF_LISTENER,
            kindOf(0x1915, 0x521f, null, null) to Kind.NRF_LOADER,
            kindOf(0x1a86, 0x7523, "USB Serial", null) to Kind.SERIAL_UNKNOWN,
            kindOf(0x046d, 0xc52b, "USB Receiver", "Logitech") to Kind.OTHER,
        )
        cases.forEachIndexed { n, (got, want) -> assertEquals("case $n", want, got) }
        assertEquals(listOf(Kind.HACKRF, Kind.MARAUDER), Kind.entries.filter { it.usable })
    }
}
