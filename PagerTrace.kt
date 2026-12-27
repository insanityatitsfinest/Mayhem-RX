package com.rocketgod.mayhem.core.pager

import java.time.Instant

/** Memory only. No disk writes until the user selects rows and a destination. */
object PagerTrace {
    const val LIMIT = 300
    private const val MAX_TEXT = 12000
    data class Entry(val id: Long, val at: Long, val source: String, val hz: Long,
                     val sampleRate: Int, val page: PagerPage, val length: Int, val radio: String) {
        val clipped get() = length > page.text.length
        val status: String by lazy {
            when {
                clipped -> "truncated"
                page.errors > 0 -> "partial"
                page.where.endsWith("BCH+K") -> "repaired"
                page.kind == PageKind.BINARY -> "binary"
                page.kind == PageKind.SECURE -> "secure"
                source == "paste" -> "pasted"
                page.kind != PageKind.ALPHA -> page.kind.label
                Ambient.decode(page.text) != null -> "weather"
                !PagerText.readable(page.text,false) -> "unrecognized"
                else -> "text"
            }
        }
        fun conversion(): String = when {
            clipped -> "Input exceeds trace limit"
            page.kind == PageKind.SECURE -> "Secure page · no conversion"
            page.kind != PageKind.ALPHA && page.kind != PageKind.BINARY -> "No conversion"
            page.errors > 0 -> Ambient.decode(page.text)?.let { "Unverified\n$it" } ?: "Partial · conversion skipped"
            source == "paste" || page.kind == PageKind.BINARY -> PagerPayload.inspect(page.text, page.kind == PageKind.BINARY)
            else -> Ambient.decode(page.text) ?: PagerPayload.inlineText(page.text)
                ?: if (PagerText.readable(page.text,false)) "Displayed as text" else PagerPayload.inspect(page.text,false)
        }
    }
    private val rows = java.util.ArrayDeque<Entry>()
    private var serial = 0L
    @Volatile var enabled = true
    @Synchronized fun add(source: String, hz: Long, rate: Int, p: PagerPage, radio: String = "") {
        if (!enabled) return
        if (rows.size == LIMIT) rows.removeFirst()
        rows.addLast(Entry(++serial, System.currentTimeMillis(), source, hz, rate,
            if (p.text.length > MAX_TEXT) p.copy(text=p.text.take(MAX_TEXT)) else p, p.text.length, radio))
    }
    fun paste(input: String) = add("paste",0,0,PagerPage("manual","",-1,PageKind.ALPHA,input))
    @Synchronized fun snapshot() = rows.toList().asReversed()
    @Synchronized fun clear() = rows.clear()

    private fun quote(s: String): String = buildString {
        append('"')
        for (c in s) when (c) {
            '"', '\\' -> { append('\\'); append(c) }
            in '\u0000'..'\u001f', in '\ud800'..'\udfff' -> append("\\u" + c.code.toString(16).padStart(4,'0'))
            else -> append(c)
        }
        append('"')
    }

    fun json(selected: List<Entry>, bodies: Boolean): String {
        val aliases = mutableMapOf<Pair<String,Long>, Int>()
        return buildString {
            append("{\n  \"format\":\"Mayhem RX pager v1\", \"app\":\"0.15\", \"includesContent\":$bodies,\n  \"pages\":[\n")
            selected.sortedBy { it.id }.forEachIndexed { i,e ->
                val p = e.page
                if (i > 0) append(",\n")
                val address = if(p.capcode < 0) "none" else "P" + aliases.getOrPut(p.protocol to p.capcode) { aliases.size+1 }
                append("    {\"utc\":\"" + Instant.ofEpochMilli(e.at) + "\",\"mode\":" + quote(e.source))
                append(",\"frequencyHz\":${e.hz},\"sampleRateHz\":${e.sampleRate},\"pager\":" + quote(address))
                append(",\"protocol\":" + quote(p.protocol) + ",\"rate\":" + quote(p.rate) + ",\"kind\":" + quote(p.kind.label))
                append(",\"baud\":${p.symbolRate}")
                append(",\"status\":" + quote(e.status) + ",\"errors\":${p.errors},\"repeat\":${p.repeat}")
                append(",\"characters\":${e.length},\"truncated\":${e.clipped},\"questionMarks\":" + p.text.count { it == '?' })
                append(",\"radio\":" + quote(e.radio))
                if (bodies && p.kind != PageKind.SECURE) {
                    append(",\"diagnostics\":" + quote(p.diagnostics))
                    append(",\"frame\":" + quote(p.where) + ",\"messageKey\":" + quote(p.key))
                    append(",\"original\":" + quote(p.text) + ",\"conversion\":" + quote(e.conversion()))
                }
                append("}")
            }
            append("\n  ]\n}\n")
        }
    }
}

object PagerBands {
    @Volatile var extra = 0
        set(value) {
            require(value == 0 || value in 400..4800)
            field = if (value == 512 || value == 1200 || value == 2400) 0 else value
        }
    // US paging allocations, 47 CFR 22.531 and 90.493. Other channels remain manually tunable.
    fun channels(band: Int): List<Long> = when (band) {
        929 -> (0 until 40).filterNot { it in listOf(1,2,3,6,10) }.map { 929_012_500L + it*25_000 }
        931 -> (0 until 40).map { 931_012_500L + it*25_000 }
        else -> listOf(152_240_000L,152_840_000L,158_100_000L,158_700_000L)
    }
}
