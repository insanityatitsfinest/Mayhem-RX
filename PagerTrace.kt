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
    // Only use records in the current review or explicitly selected for export.
    fun forCard(p: PagerPage, hz: Long, at: Long): String {
        val scope = snapshot()
        val end = scope.filter { e -> e.source=="multi" && e.hz==hz && e.page.capcode==p.capcode &&
            e.page.where==p.where && e.page.text==p.text && e.page.kind==PageKind.BINARY }
            .minByOrNull { kotlin.math.abs(it.at-at) }
        if(end!=null && kotlin.math.abs(end.at-at)<30000L) return analyze(end,scope,true)
        if(p.where.contains("fragment start · final")) return Entry(1,at,"card",hz,0,p,p.text.length,"").let { analyze(it,listOf(it),true) }
        return "Fragment only · matching log unavailable. Keep logging on to assemble the message."
    }

    fun analyze(end: Entry, scope: List<Entry>, lab: Boolean = false): String {
        val p = end.page
        if (p.kind != PageKind.BINARY || p.errors != 0 || end.clipped) return end.conversion()
        fun header(e: Entry) = e.page.where.substringAfter(" · header ","").substringBefore(" ").toIntOrNull(16)
        val h = header(end) ?: return end.conversion()
        if (!p.where.contains("K12 pass")) return end.conversion()
        if (h and 4096 != 0) return "Continued fragment · inspect final row for assembly"
        val chain = mutableListOf<Entry>()
        for (e in scope.sortedByDescending { it.id }) {
            if (e.id > end.id || e.page.kind != PageKind.BINARY || e.page.capcode != p.capcode ||
                e.hz != end.hz || e.source != end.source || e.page.rate != p.rate) continue
            val f = header(e) ?: break
            if ((f ushr 15) != (h ushr 15)) continue
            if (end.at-e.at !in 0L..240000L || e.clipped || e.page.errors != 0 ||
                !e.page.where.contains("K12 pass") || (chain.isNotEmpty() && f and 4096 == 0)) break
            chain.add(e)
            if ((f ushr 13) and 3 == 3 || chain.size >= 12) break
        }
        chain.reverse()
        if (chain.isEmpty() || chain.last().id != end.id ||
            chain.withIndex().any { (i,e) -> ((header(e)!! ushr 13) and 3) != (if(i==0) 3 else (i-1)%3) })
            return "Missing or out-of-order fragments · include all matching rows"
        val first = chain.first().page.where
        if (!first.contains(" · 8 bits per unit")) return end.conversion()
        val control = first.substringAfter(" · header ").substringAfter(" ").substringBefore(" ").toIntOrNull(16)
            ?: return end.conversion()
        val out = java.io.ByteArrayOutputStream()
        for (e in chain) {
            val words = e.page.text.trim().split(" ").map { it.toIntOrNull(16) ?: return end.conversion() }
            val last = words.last()
            val fill = if (e.id != end.id) 0 else Integer.numberOfLeadingZeros(
                if (last ushr 20 == 0) last else last xor 0x1fffff) - 11
            val bits = words.size*21-fill
            if (bits <= 0 || bits%8 != 0) return "Uncertain byte boundary · original retained"
            var left = bits/8
            var acc = 0
            var count = 0
            for (word in words) {
                acc = acc or (word shl count)
                count += 21
                while (count >= 8 && left > 0) {
                    out.write(acc and 255)
                    acc = acc ushr 8
                    count -= 8
                    left--
                }
            }
        }
        val data = out.toByteArray()
        val valid = (data.sumOf { it.toInt() and 255 }.inv() and 255) == (control ushr 13)
        val firstBytes = chain.first().page.text.trim().split(" ").size*21
        val firstOnly = !valid && chain.size>1 && firstBytes%8==0 &&
            (data.take(firstBytes/8).sumOf { it.toInt() and 255 }.inv() and 255) == (control ushr 13)
        return (if(valid) "S8 passed" else if(firstOnly) "Provisional · S8 matches first fragment only" else "Provisional · S8 mismatch") +
            " · ${chain.size} fragment(s)\n" + (if(lab) PagerPayload.lab(data,"Auto") else PagerPayload.report("FLEX",data))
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
            append("{\n  \"format\":\"Mayhem RX pager v1\", \"app\":\"0.19\", \"includesContent\":$bodies,\n  \"pages\":[\n")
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
                    append(",\"original\":" + quote(p.text) + ",\"conversion\":" + quote(analyze(e,selected)))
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
