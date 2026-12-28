package com.rocketgod.mayhem.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.rocketgod.mayhem.core.Apps
import com.rocketgod.mayhem.core.SdrEngine
import com.rocketgod.mayhem.core.pager.PagerBands
import com.rocketgod.mayhem.core.pager.PagerEngine
import com.rocketgod.mayhem.core.pager.PagerTrace
import com.rocketgod.mayhem.core.pager.PagerClip
import com.rocketgod.mayhem.core.pager.PagerPayload
import com.rocketgod.mayhem.core.pager.PagerCipher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

@Composable
private fun LogAction(label: String, tint: Color, enabled: Boolean = true, click: () -> Unit) {
    TextButton(onClick = click, enabled = enabled, contentPadding = PaddingValues(horizontal = 8.dp)) {
        Text(label, color = if (enabled) tint else Palette.muted, fontSize = 14.sp)
    }
}

@Composable
private fun LogWindow(close: () -> Unit, body: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxWidth(.96f).fillMaxHeight(.92f).background(Palette.surface, RoundedCornerShape(16.dp))
            .padding(14.dp), content = body)
    }
}

@Composable
internal fun PagerLogButton(accent: Color) {
    var open by remember { mutableStateOf(false) }
    TogglePill("LOG",open,accent) { open = true }
    if (open) LogReview(accent) { open = false }
}

@Composable
private fun LogReview(accent: Color, close: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var lab by remember { mutableStateOf(false) }
    if(lab) BinaryLab(accent) { lab=false }
    var clips by remember { mutableStateOf(false) }
    if (clips) ClipReview(accent) { clips=false }
    var records by remember { mutableStateOf(PagerTrace.snapshot()) }
    var selected by remember { mutableStateOf(setOf<Long>()) }
    var bodies by remember { mutableStateOf(false) }
    var issues by remember { mutableStateOf(false) }
    var running by remember { mutableStateOf(PagerTrace.enabled) }
    var confirm by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<PagerTrace.Entry?>(null) }
    var pending by remember { mutableStateOf<Pair<List<PagerTrace.Entry>,Boolean>?>(null) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val request = pending
        if (uri == null || request == null) {
            pending = null
            Toast.makeText(ctx,"Export cancelled",Toast.LENGTH_SHORT).show()
        } else scope.launch {
            val message = withContext(Dispatchers.IO) {
                try {
                    val json = PagerTrace.json(request.first,request.second)
                    checkNotNull(ctx.contentResolver.openOutputStream(uri,"wt")).bufferedWriter(Charsets.UTF_8).use { it.write(json) }
                    "Saved ${request.first.size} records"
                } catch (e: Exception) { "Export failed. Choose another folder." }
            }
            pending = null
            Toast.makeText(ctx,message,Toast.LENGTH_LONG).show()
        }
    }
    val shown = remember(records,issues) {
        if (issues) records.filter { it.status in setOf("binary","partial","unrecognized","repaired","truncated","pasted") } else records
    }
    LogWindow({ if (pending == null) close() }) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text("Pager log",fontSize=20.sp,color=Palette.ink,modifier=Modifier.weight(1f))
            LogAction("IQ",accent,pending==null) { clips=true }
            LogAction("Close",accent,pending==null,close)
        }
        Text("Snapshot · ${records.size}/300 in memory · " + if(running) "logging" else "paused",color=Palette.muted,fontSize=12.sp)
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            LogAction("LAB",accent) { lab=true }
            LogAction("Refresh",accent) {
                records=PagerTrace.snapshot()
                selected=selected.intersect(records.map { it.id }.toSet())
            }
            LogAction(if(running) "Pause" else "Resume",accent) { running=!running; PagerTrace.enabled=running }
            LogAction(if(issues) "Show all" else "Issues",accent) { issues=!issues; selected=emptySet() }
            LogAction(if(confirm) "Confirm clear" else "Clear",Palette.danger,pending==null) {
                if(confirm) {
                    PagerTrace.clear(); records=emptyList(); selected=emptySet(); bodies=false; confirm=false
                } else confirm=true
            }
        }
        if(shown.isEmpty()) {
            Text(if(issues) "No matching records. Try Show all." else "Receive a page, then tap Refresh. You can also use Decode and Add to log.",
                color=Palette.ink,modifier=Modifier.weight(1f))
        } else LazyColumn(Modifier.weight(1f)) {
            items(shown,key={it.id}) { e ->
                val checked=e.id in selected
                Row(Modifier.fillMaxWidth().clickable { preview=e }.padding(vertical=5.dp),verticalAlignment=Alignment.CenterVertically) {
                    Checkbox(checked,{ selected=if(it) selected+e.id else selected-e.id })
                    Column(Modifier.weight(1f)) {
                        Text("${java.time.Instant.ofEpochMilli(e.at).toString().substring(11,19)} UTC  " +
                            (if(e.hz==0L) "Manual" else String.format(Locale.US,"%.4f MHz",e.hz/1e6)),fontSize=12.sp,color=Palette.muted)
                        Text("${e.page.protocol} ${e.page.rate}  ·  ${e.status}  ·  ${e.length} chars",color=accent,fontSize=13.sp)
                        Text(e.page.text.take(90).ifBlank { "No text" },maxLines=2,color=Palette.ink,fontSize=13.sp)
                    }
                }
            }
        }
        Row(verticalAlignment=Alignment.CenterVertically,modifier=Modifier.clickable { bodies=!bodies }) {
            Checkbox(bodies,{bodies=it})
            Text("Include message contents",color=Palette.ink,fontSize=14.sp)
        }
        Text(if(bodies) "Includes original text, payloads and recovery data. Only share authorized samples. Secure bodies excluded."
             else "Metadata only. Addresses replaced by aliases. Tap a row to review.",color=if(bodies) Palette.accent2 else Palette.muted,fontSize=12.sp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement=Arrangement.SpaceBetween) {
            LogAction(if(selected.isNotEmpty()) "Deselect" else "Select listed",accent,shown.isNotEmpty()) {
                selected=if(selected.isNotEmpty()) emptySet() else shown.map {it.id}.toSet()
            }
            LogAction("Save JSON (${selected.size})",accent,selected.isNotEmpty() && pending==null) {
                pending=records.filter { it.id in selected } to bodies
                save.launch("Mayhem-Pager-${System.currentTimeMillis()}.json")
            }
        }
    }
    preview?.let { e ->
        LogWindow({ preview=null }) {
            Text("Review record",color=accent,fontSize=20.sp)
            Text(remember(e) { PagerTrace.analyze(e,records,true) + "\n\nRecord details\n" + PagerTrace.json(listOf(e),bodies=true) },color=Palette.ink,fontSize=13.sp,
                modifier=Modifier.weight(1f).verticalScroll(rememberScrollState()))
            LogAction("Back",accent) { preview=null }
        }
    }
}

@Composable
internal fun PagerBandButton(accent: Color, multi: Boolean) {
    var open by remember { mutableStateOf(false) }
    TogglePill("TUNE",open,accent) { open=true }
    if(!open) return
    var custom by remember { mutableStateOf(PagerBands.extra.takeIf { it>0 }?.toString().orEmpty()) }
    var band by remember { mutableIntStateOf(929) }
    LogWindow({open=false}) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text("Pager tuning",fontSize=19.sp,color=Palette.ink,modifier=Modifier.weight(1f))
            LogAction("Close",accent) { open=false }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Text("Automatic · POCSAG 512 / 1200 / 2400 baud\nFLEX 1600 / 3200 baud · up to 6400 bit/s",color=Palette.ink,fontSize=14.sp)
            Text("Extra POCSAG lane · experimental · blank disables it",color=Palette.muted,fontSize=12.sp)
            Row(verticalAlignment=Alignment.CenterVertically) {
                OutlinedTextField(value=custom,onValueChange={custom=it.filter(Char::isDigit).take(4)},singleLine=true,
                    modifier=Modifier.weight(1f),textStyle=TextStyle(color=Palette.ink),label={Text("400–4800 baud",color=accent)})
                LogAction("Apply",accent,custom.isEmpty() || (custom.toIntOrNull() ?: 0) in 400..4800) {
                    PagerBands.extra=custom.toIntOrNull() ?: 0
                    if (!multi && PagerBands.extra != 0 && Apps.pager.which.value == com.rocketgod.mayhem.core.apps.PagerDecoder.Which.FLEX)
                        Apps.pager.select(com.rocketgod.mayhem.core.apps.PagerDecoder.Which.BOTH)
                    open=false
                }
            }
            Text(if(multi) "US band scan · starts AUTO and clears pins" else "US channels · select a frequency",color=Palette.ink,modifier=Modifier.padding(top=12.dp))
            if(multi) {
                for((title,hz) in listOf("929 + 931 MHz · wide" to 930500000L,"929 MHz" to 929500000L,
                    "931 MHz" to 931500000L,"152 MHz" to 152540000L,"158 MHz" to 158400000L)) {
                    LogAction(title,accent,hz!=930500000L || SdrEngine.currentRate()>=3400000) {
                        PagerEngine.setHunting(true); SdrEngine.tune(hz); open=false
                    }
                }
                Text("Wide needs 3.4 MS/s or more. Choose One channel for exact frequencies.",color=Palette.muted,fontSize=12.sp)
            } else {
                Row {
                    for (b in listOf(929,931,152)) LogAction(if(b==152) "VHF" else "$b",if(band==b) accent else Palette.muted) {band=b}
                }
                for(row in PagerBands.channels(band).chunked(2)) Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceAround) {
                    for(hz in row) LogAction(String.format(Locale.US,"%.4f MHz",hz/1e6),accent) {
                        SdrEngine.tune(hz+Apps.pagerShift()); open=false
                    }
                }
            }
        }
    }
}

@Composable
private fun ClipReview(accent: Color, close: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var info by remember { mutableStateOf(PagerClip.status) }
    var result by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        while(true) {
            info=PagerClip.status
            kotlinx.coroutines.delay(350)
        }
    }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        val shot = PagerClip.saved
        if (uri != null && shot != null) scope.launch {
            busy=true
            result=withContext(Dispatchers.IO) {
                try {
                    checkNotNull(ctx.contentResolver.openOutputStream(uri,"wt")).use { shot.write(it) }
                    "Saved IQ and page diagnostics"
                } catch(e: Exception) { "Save failed. Choose another location." }
            }
            busy=false
        }
    }
    LogWindow({ if(!busy) close() }) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text("Pager IQ",color=accent,fontSize=21.sp,modifier=Modifier.weight(1f))
            LogAction("Close",accent,!busy,close)
        }
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text("Multi-channel Pagers · logging must be on. Arm before the page arrives. Capture stops after one trigger. Closing this panel leaves it armed.",color=Palette.ink)
            Text("For authorized signals only. Up to 32 MB in RAM. The ZIP includes the full radio span and page contents. Keep it private.",color=Palette.muted)
            Spacer(Modifier.height(16.dp))
            Text(if(busy) "Processing…" else info,color=accent)
            if(!busy && info=="Off") {
                LogAction("Arm for issues",accent,PagerTrace.enabled) { PagerClip.arm(true); info=PagerClip.status }
                LogAction("Arm for next page",accent,PagerTrace.enabled) { PagerClip.arm(false); info=PagerClip.status }
            }
            if(!busy && PagerClip.saved!=null) {
                LogAction("Replay locally",accent) {
                    val shot=PagerClip.saved
                    busy=true
                    scope.launch {
                        result=withContext(Dispatchers.Default) {
                            try { shot?.replay() ?: "Clip unavailable" } catch(e: Exception) { "Replay failed" }
                        }
                        busy=false
                    }
                }
                LogAction("Save private ZIP",accent) { save.launch("Mayhem-IQ-${System.currentTimeMillis()}.zip") }
            }
            if(info!="Off") LogAction("Disarm and erase",accent,!busy) { PagerClip.clear(); info=PagerClip.status; result="" }
            Text(result,color=Palette.ink)
        }
    }
}

@Composable
private fun BinaryLab(accent: Color, close: () -> Unit) {
    val ctx=LocalContext.current
    val scope=rememberCoroutineScope()
    var mode by remember { mutableStateOf("Detect") }
    var charset by remember { mutableStateOf("Auto") }
    var input by remember { mutableStateOf("") }
    var output by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    var algorithm by remember { mutableStateOf("AES-CBC") }
    var cipherKey by remember { mutableStateOf("") }
    var cipherIv by remember { mutableStateOf("") }
    var decryptOpen by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var guide by remember { mutableStateOf(false) }
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if(uri!=null) {
            busy=true
            scope.launch {
                output=withContext(Dispatchers.IO) {
                    try {
                        val clip=checkNotNull(ctx.contentResolver.openInputStream(uri)).use { stream ->
                            PagerClip.imported(stream) { json ->
                                val m=org.json.JSONObject(json)
                                require(m.getString("format")=="interleaved unsigned 8-bit I,Q")
                                longArrayOf(m.getLong("centerHz"),m.getLong("channelHz"),m.getLong("sampleRateHz"),m.getLong("bytes"))
                            }
                        }
                        clip.replay()
                    } catch(e:Exception) { "Cannot replay. Choose a valid Mayhem IQ ZIP up to 32 MB of samples." }
                    catch(e:OutOfMemoryError) { "Low memory. Clear any live IQ clip and retry." }
                }
                busy=false
            }
        }
    }
    LogWindow({ if(!busy)close() }) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text("Binary lab",color=accent,fontSize=20.sp,modifier=Modifier.weight(1f))
            LogAction("Back",accent,!busy,close)
        }
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Row {
                LogAction("Open IQ ZIP",accent,!busy) { picker.launch(arrayOf("*/*")) }
                LogAction(if(guide)"Analyzer" else "Format guide",accent,!busy) { guide=!guide }
            }
            if(guide) {
                OutlinedTextField(value=query,onValueChange={query=it.take(60)},label={Text("Search formats")},textStyle=TextStyle(color=Palette.ink))
                for(line in listOf(
                    "FLEX binary · 21-bit data words. Tap a final BIN row in LOG for automatic 8-bit assembly. K12 checks a fragment. S8 checks assembled bytes.",
                    "FLEX ALPHA · 7-bit characters. K10 checks each fragment. Missing words can leave gaps.",
                    "FLEX NUM · numeric symbols. TONE pages can have no body.",
                    "POCSAG · numeric or 7-bit text. Standard speeds are 512, 1200 and 2400 baud.",
                    "Ambient · weather station blocks and phrase tables. Forecast labels are provisional.",
                    "Base64 · printable representation of bytes. Decoded bytes may still be binary.",
                    "gzip, zlib, ZIP · one layer, first ZIP entry only, 64 KiB limit.",
                    "PNG, JPEG, GIF, RIFF, PDF, XZ, bzip2 · signature hints only.",
                    "AES-CBC, AES-CTR, AES-ECB, AES-GCM, AES-CFB, AES-OFB, 3DES-CBC · local decryption with a user-supplied key. Keys stay in memory. Padding is checked; CBC, ECB and 3DES fall back to no padding with a warning.",
                    "Score · 2 means a known file prefix, 1 plausible Unicode, 0 unknown. No score verifies the message or implies encryption."
                )) if(line.contains(query,true)) Text(line,color=Palette.ink,modifier=Modifier.padding(vertical=9.dp))
            } else if(busy) Text("Replaying recorded channel…",color=accent)
            else {
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    for(m in listOf("Detect","Hex","Base64","FLEX","POCSAG")) LogAction(if(m==mode)"✓ $m" else m,accent) {mode=m;output=""}
                }
                Text(if(mode=="POCSAG") "Paste the numeric page. Keep all spaces." else if(mode=="FLEX") "Complete 8-bit message only. Exclude headers." else "Paste payload or try the sample.",color=Palette.muted,fontSize=13.sp)
                OutlinedTextField(value=input,onValueChange={input=it.take(24576);output=""},modifier=Modifier.fillMaxWidth(),maxLines=4,textStyle=TextStyle(color=Palette.ink))
                val hint=remember(input) { PagerPayload.detect(input) }
                if(input.isNotBlank() && mode!="POCSAG" && mode!="Detect" && hint!=mode && hint in listOf("Hex","FLEX","Base64"))
                    Text("Looks like $hint · using your $mode override",color=accent)
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    for(c in listOf("Auto","UTF-8","UTF-16LE","UTF-16BE","windows-1252","ISO-8859-1","US-ASCII","Shift_JIS"))
                        LogAction(if(c==charset)"✓ $c" else c,accent) {charset=c;output=""}
                }
                Row {
                    LogAction("Inspect",accent,input.isNotBlank()) {output=PagerPayload.labInput(input,mode,charset)}
                    LogAction("Sample",accent) {input="54 65 73 74 20 70 61 67 65";mode="Detect";charset="Auto";output=PagerPayload.labInput(input,mode,charset)}
                    LogAction(if(decryptOpen)"Hide decrypt" else "Decrypt",accent,mode!="POCSAG") {decryptOpen=!decryptOpen;output=""}
                    LogAction("Clear",accent) {input="";mode="Detect";cipherKey="";cipherIv="";decryptOpen=false;output=""}
                }
                if(decryptOpen && mode!="POCSAG") {
                    Text("Local decryption · uses the selected input mode. Key stays in memory.",color=Palette.muted,fontSize=13.sp)
                    Row(Modifier.horizontalScroll(rememberScrollState())) {
                        for(c in PagerCipher.MODES) LogAction(if(c==algorithm)"✓ $c" else c,accent) {algorithm=c;output=""}
                    }
                    OutlinedTextField(value=cipherKey,onValueChange={cipherKey=it.take(256);output=""},
                        modifier=Modifier.fillMaxWidth(),singleLine=true,textStyle=TextStyle(color=Palette.ink),
                        label={Text("Key · hex or Base64",color=accent)})
                    OutlinedTextField(value=cipherIv,onValueChange={cipherIv=it.take(128);output=""},
                        modifier=Modifier.fillMaxWidth(),singleLine=true,textStyle=TextStyle(color=Palette.ink),
                        label={Text(if(algorithm=="AES-ECB") "IV · not used for ECB" else "IV / nonce · hex or Base64 · empty = zero",color=accent)})
                    Row {
                        LogAction("Run decrypt",accent,input.isNotBlank()&&cipherKey.isNotBlank()) {
                            output=PagerPayload.labDecrypt(input,mode,charset,algorithm,cipherKey,cipherIv)
                        }
                        LogAction("Clear key",accent,cipherKey.isNotBlank()||cipherIv.isNotBlank()) {cipherKey="";cipherIv="";output=""}
                    }
                }
                if(output.isNotEmpty()) androidx.compose.foundation.text.selection.SelectionContainer {
                    Text(output,color=Palette.ink,fontFamily=androidx.compose.ui.text.font.FontFamily.Monospace,fontSize=12.sp,modifier=Modifier.horizontalScroll(rememberScrollState()))
                }
            }
        }
    }
}
