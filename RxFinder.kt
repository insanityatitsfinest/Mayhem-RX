// SPDX-License-Identifier: GPL-3.0-or-later
package com.rocketgod.mayhem.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.rocketgod.mayhem.core.*

private val families = listOf("Voice", "Analog", "Sidebands & stereo", "Phase", "Keying",
    "Multilevel", "Pulse", "Grid", "Text & images", "Signaling")

private data class Destination(val app: MayhemApp, val kind: ExtraRx.Kind? = null) {
    val id = kind?.let { "mode." + it.name } ?: app.name
    val title = kind?.let {
        when(it.name){
            "FAX" -> "Weather fax"
            "HELL" -> "Feld Hell"
            "MORSE" -> "Morse to text"
            "MPX" -> "FM stereo"
            "SAU" -> "Synchronous AM · Upper"
            "SAL" -> "Synchronous AM · Lower"
            "ISB" -> "Independent sidebands"
            "RTTY" -> "Radioteletype"
            "ZVEI" -> "ZVEI-1 five-tone"
            else -> it.name
        }
    } ?: app.title
    val group = kind?.let { families[it.ordinal/5] } ?: app.category
    val detail = kind?.description ?: app.blurb
    private val aliases = when(app){
        MayhemApp.AUDIO -> if(kind==null) "listen radio stations WFM NFM FM AM SSB USB LSB RDS SAME weather alerts" else when(kind.name){
            "FAX" -> "wefax chart image"
            "RTTY" -> "baudot teleprinter"
            "HELL" -> "hellschreiber"
            "PI4" -> "pi4 dqpsk"
            "MPX" -> "music broadcast"
            else -> ""
        }
        MayhemApp.HAM -> "amateur FT8 SSTV PSK31 RTTY"
        MayhemApp.HAMPLUS -> "M17 Fusion D-Star CTCSS DCS"
        MayhemApp.SAT -> "weather pictures orbit LRPT APT Orbcomm cubesat"
        MayhemApp.FLEET -> "dPMR EDACS LTR MPT1327"
        MayhemApp.DEVICES -> "Z-Wave ISM weather sensors rtl433 EnOcean Insteon"
        MayhemApp.LIVE_EYE -> "constellation symbol rate baud"
        MayhemApp.ANALYZER -> "bits packets CRC unknown signal"
        MayhemApp.CAPTURE -> "record save IQ file samples C8"
        MayhemApp.ADSB -> "planes aircraft flights ADSB"
        MayhemApp.LOOKING_GLASS -> "sweep wide spectrum"
        MayhemApp.AIS -> "vessel boat marine"
        else -> ""
    }
    val terms = normalizeRx("$title $detail $group $aliases "+(kind?.name ?: app.tech))
}

private fun normalizeRx(s:String) = s.lowercase().filter { it.isLetterOrDigit() }
private val destinations by lazy {
    MayhemApp.entries.map { Destination(it) } + ExtraRx.Kind.values().map { Destination(MayhemApp.AUDIO,it) }
}

@Composable
internal fun RxFindButton(current: MayhemApp?, modesOnly: Boolean = false) {
    val ctx=LocalContext.current
    val prefs=remember(ctx){ ctx.getSharedPreferences("rx_navigation",0) }
    val active by SdrEngine.extra.collectAsState()
    val selected = if(current==MayhemApp.AUDIO && active!=null) "mode."+active?.name else current?.name
    var open by rememberSaveable { mutableStateOf(false) }
    if(!modesOnly) LaunchedEffect(selected) {
        if(selected!=null && current!=MayhemApp.SETTINGS) {
            val history=(listOf(selected)+prefs.getString("recent","").orEmpty().split(',')).filter { it.isNotEmpty() }.distinct().take(8)
            prefs.edit().putString("recent",history.joinToString(",")).apply()
        }
    }
    if(modesOnly) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Palette.surface)
            .clickable { open=true }.heightIn(min=48.dp).padding(horizontal=14.dp,vertical=8.dp),
            verticalAlignment=Alignment.CenterVertically) {
            Text(active?.let { families[it.ordinal/5]+"  /  "+it.name } ?: "More receive modes",Modifier.weight(1f),color=Palette.ink,fontSize=14.sp,fontWeight=FontWeight.SemiBold)
            Text("Browse  ›",color=Palette.accent,fontSize=14.sp)
        }
    } else {
        Box(Modifier.clip(RoundedCornerShape(12.dp)).background(Palette.accent.copy(alpha=.15f))
            .clickable { open=true }.height(48.dp).padding(horizontal=12.dp),contentAlignment=Alignment.Center) {
            Text("Find",fontWeight=FontWeight.Bold,fontSize=15.sp,color=Palette.accent)
        }
    }
    if(!open)return
    val radio by Radio.kind.collectAsState()
    val available=remember(radio,modesOnly) { destinations.filter {
        (!modesOnly || it.kind!=null) && !AppVisibility.hidden(it.app,radio)
    } }
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf("All") }
    val recent=remember { prefs.getString("recent","").orEmpty().split(',') }
    var pins by remember { mutableStateOf(prefs.getStringSet("pins",emptySet()).orEmpty().toSet()) }
    val tabs=if(modesOnly)listOf("All","Pinned","Recent") else listOf("All","Pinned","Recent","Apps","Modes")
    val results=remember(query,filter,available,pins) {
        val words=query.split(' ').map(::normalizeRx).filter { it.isNotBlank() }
        val filtered=available.filter { dest ->
            words.all { dest.terms.contains(it) } && when(filter){
                "Pinned" -> dest.id in pins
                "Recent" -> dest.id in recent
                "Apps" -> dest.kind==null
                "Modes" -> dest.kind!=null
                else -> true
            }
        }
        when {
            filter=="Recent" -> filtered.sortedBy { recent.indexOf(it.id) }
            words.isNotEmpty() -> filtered.sortedBy { if(normalizeRx(it.title)==normalizeRx(query)||normalizeRx(it.kind?.name.orEmpty())==normalizeRx(query))0 else 1 }
            else -> filtered.sortedBy { when {
                it.id in pins -> -100
                it.id in recent -> -50 + recent.indexOf(it.id)
                else -> 0
            } }
        }
    }
    var message by remember { mutableStateOf("") }
    Dialog(onDismissRequest={open=false},properties=DialogProperties(usePlatformDefaultWidth=false)) {
        val focus=LocalFocusManager.current
        Column(Modifier.fillMaxSize().background(Palette.paper).systemBarsPadding().imePadding()
            .padding(horizontal=16.dp),horizontalAlignment=Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                Text(if(modesOnly)"Receive modes" else "Find a tool",Modifier.weight(1f),color=Palette.ink,fontSize=21.sp,fontWeight=FontWeight.Bold)
                Text("Close",Modifier.clickable { open=false }.padding(14.dp),color=Palette.accent)
            }
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Palette.surface).padding(horizontal=14.dp),
                verticalAlignment=Alignment.CenterVertically) {
                BasicTextField(query,{query=it;filter="All";message=""}, Modifier.weight(1f).semantics { contentDescription="Search tools and protocols" }.padding(vertical=15.dp),
                    singleLine=true,textStyle=TextStyle(color=Palette.ink,fontSize=16.sp),cursorBrush=SolidColor(Palette.accent),
                    decorationBox={field-> Box { if(query.isEmpty())Text(if(modesOnly)"Try Morse or stereo" else "Try weather, FT8 or record",color=Palette.muted,fontSize=15.sp); field() } })
                if(query.isNotEmpty()) Text("Clear",Modifier.clickable { query="";filter="All" }.padding(12.dp),color=Palette.accent)
            }
            Spacer(Modifier.height(10.dp))
            SegBar(tabs,tabs.indexOf(filter),Palette.accent) { filter=tabs[it];focus.clearFocus();message="" }
            if(message.isNotBlank())Text(message,color=Palette.danger)
            val list=androidx.compose.foundation.lazy.rememberLazyListState()
            LaunchedEffect(query,filter){list.scrollToItem(0)}
            if(results.isEmpty()){
                Text(when(filter){
                    "Pinned"->"Tap the star beside a tool to pin it here."
                    "Recent"->"Tools you open appear here."
                    else->"No match. Try a shorter name or another filter."
                },Modifier.padding(20.dp),color=Palette.muted)
            }
            LazyColumn(Modifier.fillMaxWidth().weight(1f),state=list){
                items(results,key={it.id}){dest->
                    val pin=dest.id in pins
                    val here=dest.id==selected
                    Row(Modifier.fillMaxWidth().padding(vertical=3.dp).clip(RoundedCornerShape(13.dp))
                        .background(if(here)Palette.accent.copy(alpha=.12f) else Palette.surface),
                        verticalAlignment=Alignment.CenterVertically){
                        Column(Modifier.weight(1f).clickable {
                            val reason=Radio.blockedBecause(dest.app)
                            if(reason.isNotEmpty())message=reason
                            else {
                                open=false
                                RadioUi.open=false
                                if(dest.app!=current)Apps.open(dest.app)
                                dest.kind?.let { AutoPick.stop(); SdrEngine.selectExtra(it) }
                            }
                        }.padding(13.dp)){
                            Text((if(here)"OPEN  ·  " else "")+dest.group.uppercase(),color=Palette.accent,fontSize=10.sp,fontWeight=FontWeight.Bold)
                            Text(dest.title,color=Palette.ink,fontSize=16.sp,fontWeight=FontWeight.SemiBold)
                            Text(dest.detail,color=Palette.muted,fontSize=13.sp)
                        }
                        Box(Modifier.size(50.dp).semantics { contentDescription=(if(pin)"Unpin " else "Pin ")+dest.title }.clickable {
                            pins=if(pin)pins-dest.id else pins+dest.id
                            prefs.edit().putStringSet("pins",pins).apply()
                        },contentAlignment=Alignment.Center){
                            Text(if(pin)"★" else "☆",color=if(pin)Palette.accent else Palette.muted,fontSize=24.sp)
                        }
                    }
                }
            }
            if(!modesOnly)Text("Customize bottom bar",Modifier.clickable { open=false;SettingsNav.open("bar") }.padding(14.dp),color=Palette.accent)
        }
    }
}
