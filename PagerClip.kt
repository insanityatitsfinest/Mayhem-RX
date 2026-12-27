package com.rocketgod.mayhem.core.pager

import java.util.zip.ZipOutputStream
import java.util.zip.ZipEntry
import java.io.OutputStream

object PagerClip {
    private var ring: ByteArray? = null
    private var pos = 0
    private var size = 0
    private var center = 0L
    private var rate = 0
    private var issues = false
    @Volatile var status = "Off"
        private set
    @Volatile var saved: Clip? = null
        private set
    @Synchronized fun clear() {
        ring = null
        saved = null
        size = 0
        pos = 0
        status = "Off"
    }
    @Synchronized fun arm(onlyIssues: Boolean) {
        clear()
        issues = onlyIssues
        try {
            ring = ByteArray(32_000_000)
            status = if (issues) "Waiting for BIN, unknown or partial" else "Waiting for next page"
        } catch (e: OutOfMemoryError) { status = "Insufficient memory" }
    }
    @Synchronized fun feed(b: ByteArray, len: Int, hz: Long, sr: Int, reset: Boolean) {
        val a = ring ?: return
        if (reset || center != hz || rate != sr) {
            center = hz
            rate = sr
            size = 0
            pos = 0
        }
        var i = 0
        while (i < len-1) {
            val m = minOf((len-i) and -2,a.size-pos)
            b.copyInto(a,pos,i,i+m)
            pos = (pos+m)%a.size
            size = minOf(size+m,a.size)
            i += m
        }
    }
    @Synchronized fun trigger(hz: Long, p: PagerPage, settings: String) {
        val a = ring ?: return
        if (size == 0 || p.kind == PageKind.SECURE) return
        val entry = PagerTrace.Entry(1L,System.currentTimeMillis(),"multi",hz,rate,p,p.text.length,settings)
        if (issues && entry.status !in setOf("binary","unrecognized","partial","repaired")) return
        saved = Clip(a,(pos-size+a.size)%a.size,size,center,entry)
        ring = null
        status = "Captured ${size*500L/rate} ms · ${hz/1e6} MHz · ${entry.status}"
    }
    class Clip(private val a: ByteArray, private val start: Int, private val size: Int,
               private val center: Long, private val entry: PagerTrace.Entry) {
        fun write(out: OutputStream) {
            ZipOutputStream(out.buffered()).use { z ->
                z.setLevel(0)
                z.putNextEntry(ZipEntry("capture.cu8"))
                val first = minOf(size,a.size-start)
                z.write(a,start,first)
                z.write(a,0,size-first)
                z.putNextEntry(ZipEntry("page.json"))
                z.write(PagerTrace.json(listOf(entry),true).toByteArray())
                z.putNextEntry(ZipEntry("capture.json"))
                z.write("""{"format":"interleaved unsigned 8-bit I,Q","centerHz":$center,"channelHz":${entry.hz},"sampleRateHz":${entry.sampleRate},"bytes":$size,"triggerUtcMs":${entry.at}}""".toByteArray())
            }
        }
        fun replay(): String {
            val results = mutableListOf<String>()
            val rx = PagerChannelRx(entry.hz,object: PagerSink {
                override fun onPage(p: PagerPage) {
                    if (results.size >= 30 || p.kind == PageKind.SECURE) return
                    val match = p.capcode == entry.page.capcode && p.text == entry.page.text && p.kind == entry.page.kind
                    val body = if (p.kind == PageKind.BINARY) PagerPayload.inspect(p.text,true) else Ambient.decode(p.text) ?: p.text
                    results.add("${p.protocol} ${p.rate} · errors ${p.errors}" + (if(match) " · matches original" else "") + "\n" + body.take(1500))
                }
            })
            rx.configure(center,entry.sampleRate)
            val i = FloatArray(16384)
            val q = FloatArray(i.size)
            var at = start
            var left = size/2
            while (left > 0) {
                val n = minOf(i.size,left)
                var si = 0f
                var sq = 0f
                for(k in 0 until n) {
                    i[k]=(a[at].toInt() and 255).toFloat()
                    q[k]=(a[at+1].toInt() and 255).toFloat()
                    si+=i[k]; sq+=q[k]
                    at=(at+2)%a.size
                }
                for(k in 0 until n) { i[k]-=si/n; q[k]-=sq/n }
                rx.process(i,q,n)
                left-=n
            }
            return results.joinToString("\n\n").ifEmpty { "No complete pages replayed. The clip may lack sync or earlier fragments." }
        }
    }
}
