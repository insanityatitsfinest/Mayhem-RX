package com.rflab.radio.ui

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rflab.radio.service.RadioService
import com.rflab.radio.test.Journal
import com.rflab.radio.test.TestKind
import com.rflab.radio.test.Verdict
import com.rflab.radio.test.clockText
import com.rflab.radio.test.percentText
import com.rflab.radio.test.verdictWords
import com.rflab.radio.test.whenText
import com.rflab.radio.usb.Kind
import com.rflab.radio.usb.Plugged

/** One saved test, with its verdict worked out once when it is loaded. */
data class Entry(val journal: Journal, val verdict: Verdict)

/** Everything in one column, at most 640 dp wide, centered. */
@Composable
fun Centered(content: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}

@Composable
fun Panel(content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

@Composable
fun Body(text: String) {
    Text(text, style = MaterialTheme.typography.bodyLarge)
}

@Composable
fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleLarge)
}

@Composable
fun BigButton(text: String, onClick: () -> Unit, enabled: Boolean = true, modifier: Modifier = Modifier) {
    Button(onClick = onClick, enabled = enabled, modifier = modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Text(text, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
fun OutlinedBigButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    OutlinedButton(onClick = onClick, modifier = modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Text(text, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
fun Header() {
    Column {
        Text("RF Lab", style = MaterialTheme.typography.headlineMedium)
        Body("Test version. It only listens.")
    }
}

@Composable
fun PluggedCard(plugged: List<Plugged>, onAllow: (Plugged) -> Unit) {
    SectionTitle("Plugged in")
    val shown = plugged.filter { it.kind != Kind.OTHER }
    if (plugged.isEmpty()) {
        Panel { Body("Nothing is plugged in. Connect the HackRF with a USB data cable. On a OnePlus, turn on OTG in Settings first.") }
    } else if (shown.isEmpty()) {
        Panel { Body("A USB device is plugged in, but it isn't a radio this app knows about.") }
    }
    shown.forEach { p ->
        Panel {
            Text(p.kind.label, style = MaterialTheme.typography.titleMedium)
            when (p.kind) {
                Kind.HACKRF, Kind.MARAUDER ->
                    if (p.hasPermission) {
                        Body("Ready.")
                    } else {
                        Body("The app needs your OK to use it. Check the box that says always, so it can start again by itself if the cable slips.")
                        BigButton("Allow", onClick = { onAllow(p) })
                    }
                Kind.SERIAL_UNKNOWN -> Body("This app doesn't know what it is. This test version doesn't use it.")
                else -> Body("Recognized. This test version doesn't use it yet.")
            }
        }
    }
}

@Composable
fun BeforeCard(notices: Boolean, batteryFree: Boolean, samsung: Boolean, onNotices: () -> Unit, onBattery: () -> Unit) {
    SectionTitle("Before you start")
    Panel {
        if (!notices) {
            Body("Notifications let RF Lab show that a test is running.")
            BigButton("Allow notifications", onClick = onNotices)
        }
        if (!batteryFree) {
            Body("Without this, Android may stop a test when the screen is off.")
            BigButton("Let the app keep running with the screen off", onClick = onBattery)
        }
        if (samsung) {
            Body("On a Samsung phone, also add RF Lab under Settings, Battery, Background usage limits, Never sleeping apps.")
        }
    }
}

@Composable
fun GpsCard(on: Boolean, enabled: Boolean, note: String, onChange: (Boolean) -> Unit) {
    Panel {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(value = on, enabled = enabled, role = Role.Switch, onValueChange = onChange),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Use GPS during tests B and C", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f).padding(end = 12.dp))
            Switch(checked = on, onCheckedChange = null, enabled = enabled)
        }
        Body("Only counts fixes and keeps where each recording was made, on this phone. The report never holds a place.")
        if (note.isNotEmpty()) Body(note)
    }
}

/** What to set up for each test, in plain words. */
fun setupText(kind: TestKind): String = when (kind) {
    TestKind.A -> "Connect the HackRF straight into the phone with a USB data cable. The screen stays on during this test."
    TestKind.B -> "Connect the HackRF straight into the phone with a USB data cable. After you press Start, turn the screen off."
    TestKind.C -> "Connect the HackRF and the Marauder to a powered USB hub, and plug the hub into the phone. After you press Start, turn the screen off."
}

@Composable
fun TestCard(kind: TestKind, latestText: String, problem: String?, onStart: () -> Unit) {
    Panel {
        Text("Test ${kind.id}: ${kind.title}", style = MaterialTheme.typography.titleMedium)
        Body("Takes ${kind.minutes} minutes.")
        Body(setupText(kind))
        Body(latestText)
        BigButton("Start test ${kind.id}", onClick = onStart, enabled = problem == null)
        if (problem != null) Body(problem)
    }
}

/** Shown while a test runs. It reads the live numbers itself, so the rest of the screen doesn't redraw every second. */
@Composable
fun RunningCard(onStop: () -> Unit) {
    val live by RadioService.live.collectAsStateWithLifecycle()
    val j = live ?: return
    val kind = TestKind.of(j.test) ?: return
    Panel {
        Text("Test ${kind.id} is running", style = MaterialTheme.typography.titleLarge)
        Body("${kind.title}.")
        Body("Time done: ${clockText(j.seconds)}. Time left: ${clockText(kind.minutes * 60 - j.seconds)}.")
        Body(
            when {
                j.hackrfOn -> "HackRF: recording."
                j.seconds == 0 -> "HackRF: waiting for it to answer."
                else -> "HackRF: dropped off, trying again."
            },
        )
        val lost = j.lostTimes?.toString() ?: "not counted by this board's firmware"
        if (j.seconds > 0) Body("Times samples were lost: $lost. Samples that arrived: ${percentText(j.arrivedPerMille)}.")
        if (kind.marauder) Body("Marauder: ${marauderWords(j)}. Networks heard: ${j.networksHeard}.")
        if (kind.screenOff) {
            Body("Keep the screen off. This test only counts with the screen off.")
        } else {
            Body("Keep the screen on. It stays on during this test.")
        }
        OutlinedBigButton("Stop the test", onClick = onStop)
    }
}

private fun marauderWords(j: Journal): String = when {
    j.marauderOn -> "listening"
    j.marauderVersion.isEmpty() && j.marauderSeconds == 0 -> "waiting for it to answer"
    else -> "not listening right now"
}

@Composable
fun TroubleCard(message: String) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
        Column(Modifier.padding(16.dp)) {
            Text(message, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onErrorContainer)
        }
    }
}

@Composable
fun ResultCard(e: Entry, onShare: () -> Unit, onCopy: () -> Unit) {
    val kind = TestKind.of(e.journal.test)
    Panel {
        Text("Test ${e.journal.test}: ${kind?.title ?: "Unknown test"}", style = MaterialTheme.typography.titleMedium)
        Body(whenText(e.journal.startedMs))
        Text(verdictWords(e.verdict.result), style = MaterialTheme.typography.titleMedium)
        e.verdict.reasons.forEach { Body(it) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BigButton("Share report", onClick = onShare, modifier = Modifier.weight(1f))
            OutlinedBigButton("Copy", onClick = onCopy, modifier = Modifier.weight(1f))
        }
    }
}

/** Plain text and a chooser, so the report can go to any app the person picks. */
fun shareReport(context: Context, text: String) {
    val send = Intent(Intent.ACTION_SEND)
        .setType("text/plain")
        .putExtra(Intent.EXTRA_SUBJECT, "RF Lab test report")
        .putExtra(Intent.EXTRA_TEXT, text)
    runCatching { context.startActivity(Intent.createChooser(send, "Share report")) }
}

fun copyReport(context: Context, text: String) {
    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("RF Lab test report", text))
    Toast.makeText(context, "Report copied.", Toast.LENGTH_SHORT).show()
}

fun Context.findActivity(): Activity? {
    var c: Context = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}
