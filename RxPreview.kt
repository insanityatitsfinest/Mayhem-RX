// SPDX-License-Identifier: GPL-3.0-or-later
package com.rocketgod.mayhem.ui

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
            kind == ExtraRx.Kind.MPX -> "Check stereo · Left then right"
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
                        .setChannelMask(if (kind == ExtraRx.Kind.MPX) AudioFormat.CHANNEL_OUT_STEREO else AudioFormat.CHANNEL_OUT_MONO).build())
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
