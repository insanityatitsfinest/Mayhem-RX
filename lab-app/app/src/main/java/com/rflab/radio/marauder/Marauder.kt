package com.rflab.radio.marauder

import com.rflab.radio.core.BoardListener
import com.rflab.radio.core.End
import com.rflab.radio.core.Heard
import com.rflab.radio.core.ListeningBoard
import com.rflab.radio.usb.Cp210x
import com.rflab.radio.usb.Ticker
import com.rflab.radio.usb.UsbLink
import com.rflab.radio.usb.present
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicBoolean

/** Channels to go round while watching. 1, 6 and 11 carry most Wi-Fi, so they come round every time. */
internal val HOPS: List<Int> = listOf(2, 3, 4, 5, 7, 8, 9, 10).flatMap { listOf(1, 6, 11, it) }

/** A second lock: words from Marauder's transmit and attack commands. Nothing sent here can contain one. */
internal val BANNED = Regex(
    "\\b(attack|deauth|beaconspam|beacon\\s+spam|probe\\s*flood|rickroll|spoof|inject|evilportal|evil-portal|karma|siggen|badusb)\\b|-t\\s",
    RegexOption.IGNORE_CASE,
)

private val BEACON = Regex(
    "(-\\d+) Ch: *(\\d+) (?:BSSID: *)?((?:[0-9a-f]{2}:){5}[0-9a-f]{2}) ESSID: ?(.*?)(?: [0-9A-F]{2} [0-9A-F]{2})?$",
    RegexOption.IGNORE_CASE,
)
/** What it prints when it starts, and in its help. */
private val VERSION = Regex("(?:ESP32 Marauder)?\\s*(v\\d+\\.\\d+(?:\\.\\d+)?)\\s*")
/** A line of its help, or its start-up banner. The echo of our own command ("#help") matches neither. */
private val MARAUDER_SAYS = Regex("^(?:> ?)*\\s*(?:sniffbeacon\\b|stopscan\\b)|ESP32 Marauder")

/** The first words of an ESP32 that has just restarted. A restart ends the scan, but the board would go on answering. */
private val RESTARTED = Regex("^rst:0x")

internal fun parseBeacon(line: String): Heard? {
    val m = BEACON.find(line.trimEnd()) ?: return null
    val (dbm, channel, mac, essid) = m.destructured
    val address = mac.uppercase()
    var name = essid.trim().take(64)
    if (name.uppercase() == address) name = ""   // it prints the address for a network that hides its name
    return Heard(address, name, dbm.toIntOrNull() ?: return null, channel.toIntOrNull() ?: return null)
}

/** Everything that can ever be sent to the board. There is no free text. */
private sealed class Command(val text: String) {
    data object Help : Command("help")
    data object Beacons : Command("sniffbeacon")
    data object Stop : Command("stopscan")
    /** Only moves where it listens. */
    class Channel(hop: Int) : Command("channel -s ${HOPS[hop % HOPS.size]}")
}

/** Listens to Wi-Fi beacons through an ESP32 Marauder. One object for every run; [link] is closed when the run ends. */
class Marauder internal constructor(private val link: UsbLink, private val ticker: Ticker) : ListeningBoard {
    constructor(link: UsbLink) : this(link, Ticker.System)

    @Volatile private var stopping = false
    private val used = AtomicBoolean()
    private val serial = Cp210x(link)

    override fun stop() { stopping = true }

    override fun run(listener: BoardListener): End {
        if (!used.compareAndSet(false, true)) return End.Refused("This board connection was already used.")
        var claimed = false
        try {
            if (stopping) return End.Stopped
            if (!link.claim()) {
                return if (link.present()) End.Refused("Another app is using the board. Close that app and try again.")
                else End.Gone("The board was unplugged.")
            }
            claimed = true
            if (!serial.open(BAUD)) return End.Gone("The board didn't answer on USB. Unplug it and plug it back in.")
            val end = listen(listener)
            if (end !is End.Refused) {   // nothing more goes to a board that isn't a Marauder
                if (send(Command.Stop)) ticker.sleep(150)
            }
            return end
        } catch (e: Exception) {
            return if (stopping) End.Stopped else End.Gone("The board stopped: ${e.message}")
        } finally {
            if (claimed) runCatching { serial.close() }
            runCatching { link.close() }
        }
    }

    private fun send(command: Command): Boolean {
        check(!BANNED.containsMatchIn(command.text)) { "That command transmits." }
        return serial.write((command.text + "\r\n").toByteArray(Charsets.US_ASCII))
    }

    private fun now() = ticker.nanos() / 1_000_000

    private fun listen(listener: BoardListener): End {
        val gone = End.Gone("The board was unplugged.")
        val buf = ByteArray(4096)
        val line = ByteArrayOutputStream()
        var version = ""
        var confirmed = 0L        // when it first showed it is a Marauder, 0 before that
        var sniffing = false
        var restarted = false
        var hop = 0
        var helps = 1
        val started = now()
        var lastLine = started
        var lastHop = started
        var lastCheck = started
        if (!send(Command.Help)) return gone

        while (!stopping) {
            val before = now()
            val n = serial.read(buf, 100)
            var time = now()
            if (n > 0) {
                for (i in 0 until n) {
                    if (buf[i] != '\n'.code.toByte()) {
                        if (line.size() < 1024) line.write(buf[i].toInt())
                        continue
                    }
                    val text = clean(line.toByteArray())
                    line.reset()
                    lastLine = time
                    restarted = false
                    listener.onAlive()
                    VERSION.matchEntire(text)?.let { version = it.groupValues[1] }
                    if (confirmed == 0L && MARAUDER_SAYS.containsMatchIn(text)) confirmed = maxOf(time, 1)
                    if (sniffing && RESTARTED.containsMatchIn(text)) return End.Gone("The Marauder restarted by itself.")
                    if (sniffing) parseBeacon(text)?.let(listener::onHeard)
                }
            } else {
                if (time - before < 50) { ticker.sleep(50); time = now() }   // a pulled cable fails at once: don't spin
                if (time - lastCheck >= 1000) {
                    lastCheck = time
                    if (!link.present()) return gone
                }
            }

            if (!sniffing) {
                // once confirmed, give the version a moment to come in
                if (confirmed != 0L && (version.isNotEmpty() || time - confirmed >= 1000)) {
                    listener.onReady(version)
                    if (!send(Command.Stop) || !send(Command.Beacons)) return gone   // it ignores a new scan while one runs
                    sniffing = true
                    lastLine = time
                    lastHop = time
                } else if (confirmed == 0L && time - started >= 6000) {
                    return End.Refused("This board doesn't answer like a Marauder.")
                } else if (confirmed == 0L && helps < 2 && time - started >= 3000) {
                    helps++
                    if (!send(Command.Help)) return gone
                }
                continue
            }
            if (time - lastLine >= 60_000) return End.Gone("The board has gone quiet.")
            if (time - lastLine >= 30_000 && !restarted) {
                restarted = true
                if (!send(Command.Stop) || !send(Command.Beacons)) return gone
            }
            if (time - lastHop >= HOP_MS) {
                lastHop = time
                if (!send(Command.Channel(hop))) return gone
                hop = (hop + 1) % HOPS.size
            }
        }
        return End.Stopped
    }

    private fun clean(raw: ByteArray): String = String(raw, Charsets.UTF_8).filter {
        it == '\t' || it.category !in UNPRINTABLE
    }.trimEnd()

    private companion object {
        const val BAUD = 115200
        const val HOP_MS = 1500L
        val UNPRINTABLE = setOf(CharCategory.CONTROL, CharCategory.FORMAT, CharCategory.UNASSIGNED, CharCategory.PRIVATE_USE,
            CharCategory.LINE_SEPARATOR, CharCategory.PARAGRAPH_SEPARATOR)
    }
}
