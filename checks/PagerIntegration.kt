import com.rocketgod.mayhem.core.pager.*

fun main() {
    fun partEntry(id:Long, header:String, body:String) = PagerTrace.Entry(id,id,"multi",100L,3840000,
        PagerPage("FLEX","6400",7L,PageKind.BINARY,body,"test · header "+header+" · K12 pass · 8 bits per unit"),body.length,"")
    val startEntry=partEntry(1,"007000 17C080",List(8){"000000"}.joinToString(" "))
    val endEntry=partEntry(2,"000000","1FFF41")
    check(PagerTrace.analyze(endEntry,listOf(startEntry,endEntry)).contains("S8 passed · 2 fragment"))
    check(PagerTrace.analyze(endEntry,listOf(endEntry)).contains("Missing"))
    check(PagerTrace.analyze(endEntry,listOf(startEntry.copy(hz=99L),endEntry)).contains("Missing"))
    PagerClip.arm(true)
    val block = ByteArray(65536) { it.toByte() }
    repeat(490) { PagerClip.feed(block,block.size,930500000L,3840000,false) }
    PagerClip.trigger(929620000L,PagerPage("FLEX","6400",1L,PageKind.BINARY,"012345"),"test")
    val clip = checkNotNull(PagerClip.saved)
    clip.write(java.io.File("test.zip").outputStream())
    java.util.zip.ZipFile("test.zip").use { zip ->
        check(zip.getEntry("capture.cu8").size == 32000000L && zip.size()==3)
    }
    PagerClip.clear()
    check(PagerClip.saved==null)
    println("IQ buffer and ZIP checks passed")
    val pages = mutableListOf<PagerPage>()
    val sink = object : PagerSink {
        override fun onPage(p: PagerPage) { pages.add(p) }
    }
    // Synthetic discriminator samples, with one uncorrectable word straddling characters.
    val text = "THE QUICK BROWN FOX ".repeat(90) + "END"
    val words = PagerCheck.pack(text)
    for (baud in listOf(512,1200,2400,400,600,1800,3600,4800)) {
        pages.clear()
        val rx = PocsagDecoder(sink, 48000.0)
        PagerBands.extra = baud
        var sent = 0L
        var angle = 0.0
        if (baud == 2400) PagerClip.arm(false)
        fun feed(word: Int) {
            val start = sent
            sent += 32
            val from = (start*48000+baud-1)/baud
            val to = (sent*48000+baud-1)/baud
            val samples = FloatArray((to-from).toInt()) {
                val bit = ((from+it)*baud/48000-start).toInt()
                if (word ushr (31-bit) and 1 == 1) 1f else -1f
            }
            if (baud == 2400) {
                val iq = ByteArray(samples.size*10)
                for (j in 0 until iq.size/2) {
                    angle += 2*Math.PI*(30000+4500*samples[j/5])/240000
                    iq[2*j]=(127+100*Math.cos(angle)).toInt().toByte()
                    iq[2*j+1]=(127+100*Math.sin(angle)).toInt().toByte()
                }
                PagerClip.feed(iq,iq.size,930000000L,240000,false)
            }
            rx.push(samples,samples.size)
        }
        repeat(20) { feed(0xAAAAAAAA.toInt()) }
        feed(PocsagDecoder.SYNC)
        feed(PagerBch.encode((123 shl 2) or 3))
        for (i in words.indices) {
            if ((i+1)%16 == 0) feed(PocsagDecoder.SYNC)
            feed(PagerBch.encode(0x100000 or words[i]) xor (if (i==7) 7 else 0))
        }
        if ((words.size+1)%16 == 0) feed(PocsagDecoder.SYNC)
        repeat(2) { feed(PocsagDecoder.IDLE) }
        val p = pages.single { it.capcode == 984L }
        if (baud == 2400) {
            PagerClip.trigger(930030000L,p,"test")
            val result = checkNotNull(PagerClip.saved).replay()
            val zip = java.io.ByteArrayOutputStream()
            checkNotNull(PagerClip.saved).write(zip)
            val imported=PagerClip.imported(zip.toByteArray().inputStream()) { meta ->
                longArrayOf(930000000L,930030000L,240000L,meta.substringAfter("\"bytes\":").substringBefore(",").toLong())
            }
            check(imported.replay().contains("THE QUICK"))
            println("IQ import checks passed")
            check(result.contains("matches original")) { result.take(120) }
            println("Synthetic IQ replay checks passed")
            PagerClip.clear()
        }
        check(p.symbolRate == baud && p.errors == 1 && p.text == text.replaceRange(20,23,"???")) { "POCSAG $baud, ${p.text.take(50)} length ${p.text.length}" }
        println("POCSAG $baud recovered the full suffix")
    }
    pages.clear()
    PagerBands.extra = 0
    check(listOf(929,931,152).flatMap { PagerBands.channels(it) }.distinct().size == 79)
    check(929662500L in PagerBands.channels(929) && 931937500L in PagerBands.channels(931))
    val example=PagerPage("FLEX","6400",987654321L,PageKind.ALPHA,"test \"quote\"\nnext","C01 F005 A",1,diagnostics="test-words",symbolRate=3200)
    repeat(305) { PagerTrace.add("multi",929662500L,3840000,example) }
    PagerTrace.enabled=false
    PagerTrace.paste("excluded")
    val records=PagerTrace.snapshot()
    check(records.size==300 && records.last().id==6L && records.first().id==305L)
    val meta=PagerTrace.json(records.take(2),false)
    val full=PagerTrace.json(records.take(2),true)
    check(!meta.contains("test-words") && !meta.contains("quote") && !meta.contains("987654321"))
    check(full.contains("test-words") && !full.contains("987654321") && full.contains("3200"))
    java.io.File("trace-test.json").writeText(full)
    PagerTrace.clear()
    check(PagerTrace.snapshot().isEmpty())
    PagerTrace.enabled=true
    println("Log and channel tests passed")
    // Exercise actual FLEX reassembly and expiry at the decoded-word boundary.
    val flex = FlexDecoder(sink, 48000.0)
    val clazz = flex.javaClass
    val alpha = clazz.declaredMethods.single { it.name == "alpha" }.apply { isAccessible = true }
    val frame = clazz.getDeclaredMethod("decodeFrame").apply { isAccessible = true }
    val time = clazz.getDeclaredField("heardS").apply { isAccessible = true }
    fun part(sec: Double, seq: Int, more: Boolean, body: String) {
        time.setDouble(flex,sec)
        frame.invoke(flex)
        val header = (seq shl 11) or (if (more) 1024 else 0)
        val payload = body[0].code or (body[1].code shl 7) or (body[2].code shl 14)
        fun sum(x: Int) = (x and 255) + ((x ushr 8) and 255) + (x ushr 16)
        val k = (sum(header)+sum(payload)).inv() and 1023
        alpha.invoke(flex,intArrayOf(header or k,payload),BooleanArray(2),0,1,1,123L,5,"test")
    }
    part(0.0,3,true,"_AB")
    part(1.0,3,true,"_AB")
    part(190.0,0,true,"CDE")
    part(191.0,0,true,"CDE")
    part(350.0,1,false,"FGH")
    check(pages.single().text == "ABCDEFGH" && pages.single().errors == 0)
    alpha.invoke(flex,intArrayOf(3 shl 11,65 shl 7),BooleanArray(2),0,1,1,555L,5,"test")
    check(pages.last().text == "A" && pages.last().errors > 0)
    val valid = ((24+128+32).inv() and 1023) or (3 shl 11)
    alpha.invoke(flex,intArrayOf(valid,65 shl 7),BooleanArray(2),0,1,1,555L,5,"test")
    check(pages.last().errors == 0 && pages.last().repeat == 2)
    val raw = clazz.getDeclaredField("phaseRaw").apply { isAccessible = true }.get(flex) as IntArray
    val word = PagerBch.flexWord(65 shl 7)
    var recoveredCount = 0
    var uncertainCount = 0
    for (a in 0..29) for (b in a+1..30) for (c in b+1..31) {
        raw[1] = word xor (1 shl a) xor (1 shl b) xor (1 shl c)
        alpha.invoke(flex,intArrayOf(valid,0),booleanArrayOf(false,true),0,1,1,
            10000L+recoveredCount+uncertainCount,5,"test")
        val page = pages.last()
        if (page.errors == 0) {
            check(page.text == "A" && page.where.contains("BCH+K"))
            recoveredCount++
        } else {
            check(page.text.isEmpty())
            uncertainCount++
        }
    }
    check(recoveredCount > 0 && uncertainCount > 0 && recoveredCount + uncertainCount == 4960)
    val second = 66 or (67 shl 7) or (68 shl 14)
    val first = (65 shl 7) or (65 shl 14)
    fun sum(d: Int) = (d and 255) + ((d ushr 8) and 255) + (d ushr 16)
    val pairHeader = (3 shl 11) or ((24 + sum(first) + sum(second)).inv() and 1023)
    var paired = 0
    for (mask in 0..28) {
        raw[1] = PagerBch.flexWord(first) xor 7
        raw[2] = PagerBch.flexWord(second) xor (7 shl mask)
        alpha.invoke(flex,intArrayOf(pairHeader,0,0),booleanArrayOf(false,true,true),0,1,2,30000L+mask,5,"test")
        val result = pages.last()
        if (result.errors == 0) {
            check(result.text == "AABCD" && result.where.contains("BCH+K"))
            paired++
        } else check(result.text.isEmpty())
    }
    check(paired > 0)
    val binaryMethod = clazz.declaredMethods.single { it.name == "binary" }.apply { isAccessible = true }
    val control = (190 shl 13) or 128
    val octet = 65 or (0x1fff shl 8)
    val binaryHeader = (3 shl 13) or ((96 + sum(control) + sum(octet)).inv() and 4095)
    for (flip in 0..1) {
        binaryMethod.invoke(flex,intArrayOf(binaryHeader xor flip,control,octet),BooleanArray(3),0,1,2,99L,PageKind.BINARY,"test")
        val bin = pages.last()
        check(bin.errors == flip)
        check(bin.where.contains(if (flip == 0) "1 payload bytes · S8 pass" else "K12 fail"))
    }
    val fixtures=java.io.File("checks/flex20.tsv").readLines()
    check(fixtures.size==27)
    for ((idx,line) in fixtures.withIndex()) {
        val (name,status,expected,groups)=line.split('\t')
        val fragments=groups.split(';')
        val sequence=fragments.mapIndexed { j,part ->
            val w=part.split(' ').map { it.toInt(16) }.toIntArray()
            if(name.startsWith("alpha")) {
                alpha.invoke(flex,w,BooleanArray(w.size),0,1,w.size-1,90001L,5,"test")
            } else {
                binaryMethod.invoke(flex,w,BooleanArray(w.size),0,1,w.size-1,80000L+idx,PageKind.BINARY,"test")
            }
            val p=pages.last()
            PagerTrace.Entry(j.toLong(),j.toLong(),"test",100L,3840000,p,p.text.length,"")
        }
        val end=sequence.last()
        if(name.startsWith("alpha"))check(end.page.text==expected && end.page.errors==0)
        else if(status=="-")check(end.page.errors>0)
        else {
            val result=PagerTrace.analyze(end,sequence)
            check(result.endsWith(expected.chunked(2).joinToString(" "))) { "$name byte mismatch ${result.take(110)}" }
            check(if(status=="whole") result.startsWith("S8 passed") else result.contains("first fragment only")) { name }
        }
    }
    println("27 FLEX reference checks passed")
    println("FLEX binary checks passed")
    println("FLEX paired candidates=$paired")
    println("FLEX three-bit patterns recovered=$recoveredCount ambiguous=$uncertainCount")
    println("FLEX kept the active multipart message past 240 seconds")
    check(PagerTrace.forCard(endEntry.page,100L,2L).contains("Fragment only"))
    PagerTrace.add("multi",100L,3840000,startEntry.page)
    PagerTrace.add("multi",100L,3840000,endEntry.page)
    check(PagerTrace.forCard(endEntry.page,100L,System.currentTimeMillis()).contains("2 fragment"))
    PagerTrace.clear()
    println("Multipart and card checks passed")
}
