// SPDX-License-Identifier: GPL-3.0-or-later
package com.rocketgod.mayhem.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.ui.graphics.asImageBitmap
import com.rocketgod.mayhem.core.SdrEngine
import android.media.AudioFormat
import android.media.AudioTrack
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import com.rocketgod.mayhem.core.ExtraRx
import kotlinx.coroutines.*

@Composable
internal fun RxPreview(kind: ExtraRx.Kind, pitch: Int, accent: Color) {
    var playing by remember(kind, pitch) { mutableStateOf(false) }
    var failed by remember(kind, pitch) { mutableStateOf(false) }
    TextButton(onClick = { failed = false; playing = !playing }) {
        Text(when {
            playing -> "Stop preview"
            failed -> "Audio unavailable · Retry"
            kind == ExtraRx.Kind.MPX || kind == ExtraRx.Kind.ISB -> "Check stereo · Left then right"
            kind.digital() -> "Play sample · 1200 Bd · 2 s"
            else -> "Play synthetic signal · 2 s"
        }, color = accent)
    }
    if (playing) LaunchedEffect(kind, pitch) {
        try {
            withContext(Dispatchers.Default) {
                val pcm = ExtraRx.preview(kind, pitch)
                ensureActive()
                val track = AudioTrack.Builder()
                    .setAudioFormat(AudioFormat.Builder().setSampleRate(48000)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(if (kind == ExtraRx.Kind.MPX || kind == ExtraRx.Kind.ISB) AudioFormat.CHANNEL_OUT_STEREO else AudioFormat.CHANNEL_OUT_MONO).build())
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .setBufferSizeInBytes(pcm.size * 2).build()
                try {
                    check(track.write(pcm, 0, pcm.size) == pcm.size)
                    ensureActive()
                    track.play()
                    delay(2100)
                } finally { track.release() }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: RuntimeException) {
            failed = true
        } finally { playing = false }
    }
}

@Composable
internal fun ReadPanel(rx: ExtraRx.Kind, accent: Color) {
    val speed by SdrEngine.readerSpeed.collectAsState()
    val reverse by SdrEngine.reverse.collectAsState()
    val speeds = when (rx) {
        ExtraRx.Kind.MORSE -> listOf(10,15,20,25,30)
        ExtraRx.Kind.RTTY -> listOf(45,50,75,100)
        ExtraRx.Kind.ASCII -> listOf(50,75,110,150,300)
        ExtraRx.Kind.FAX -> listOf(60,90,120,240)
        else -> emptyList()
    }
    if (speeds.isNotEmpty()) SegBar(speeds.map { if (it==45) "45.45" else it.toString() }, speeds.indexOf(speed),accent) {
        SdrEngine.setReaderSpeed(speeds[it])
    }
    if (rx!=ExtraRx.Kind.MORSE) SegBar(listOf("Normal","Reverse"), if (reverse) 1 else 0,accent) { if ((it==1)!=reverse) SdrEngine.flipReader() }
    if (rx==ExtraRx.Kind.FAX || rx==ExtraRx.Kind.HELL) {
        val pixels by SdrEngine.picture.collectAsState()
        val w = if (rx==ExtraRx.Kind.FAX) 512 else 240
        val frame = remember(pixels,w) {
            pixels?.takeIf { it.size == if (w==512) 512*240 else 240*28 }?.let {
                android.graphics.Bitmap.createBitmap(it,w,it.size/w,android.graphics.Bitmap.Config.ARGB_8888).asImageBitmap()
            }
        }
        if (frame!=null) androidx.compose.foundation.Image(frame,rx.description,
            modifier=androidx.compose.ui.Modifier.fillMaxWidth().aspectRatio(frame.width.toFloat()/frame.height))
        else Text("Waiting for live samples",color=accent)
    } else {
        val decoded by SdrEngine.symbols.collectAsState()
        androidx.compose.foundation.text.selection.SelectionContainer {
            Text(decoded.ifBlank { "Waiting for live text" },fontFamily=Mono,color=accent)
        }
    }
}

@Composable
internal fun RxHealth() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val rate by SdrEngine.rateHz.collectAsState()
    var thermal by remember { mutableStateOf("") }
    LaunchedEffect(context) {
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            val pm = context.getSystemService(android.os.PowerManager::class.java)
            while (isActive) {
                thermal = when (pm?.currentThermalStatus) {
                    0 -> "Normal"
                    1 -> "Light throttling"
                    2 -> "Moderate throttling"
                    3,4,5,6 -> "Hot · lower sample rate"
                    else -> "Thermal state unavailable"
                }
                delay(3000)
            }
        }
    }
    var show by remember { mutableStateOf(false) }
    TextButton(onClick={show=!show}) {
        Text("%.2f MS/s · %.1f MB/s IQ8 · %s".format(rate/1e6,rate*2/1e6,thermal))
    }
    if(show) Text("HackRF IQ8 estimate · %.2f GB/min. Use Capture for authorized raw IQ. Encrypted payloads stay encrypted. Raw symbols may be noise. Use Ham Radio for FT8, PSK31 and SSTV, or Read for live text and images.".format(rate*120/1e9),color=Palette.muted)
}
