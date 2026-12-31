package com.rflab.radio.ui

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.usb.UsbManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rflab.radio.service.Journals
import com.rflab.radio.service.RadioService
import com.rflab.radio.test.Ended
import com.rflab.radio.test.TestKind
import com.rflab.radio.test.judge
import com.rflab.radio.test.reportText
import com.rflab.radio.test.verdictWords
import com.rflab.radio.test.whenText
import com.rflab.radio.usb.Kind
import com.rflab.radio.usb.Plugged
import com.rflab.radio.usb.Radios
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

const val PREFS = "rflab"
const val KEY_GPS = "gps_b_c"

/** Reads the saved tests off the main thread, newest first. */
suspend fun loadEntries(context: Context): List<Entry> = withContext(Dispatchers.IO) {
    Journals.all(context).map { Entry(it, judge(it)) }
}

fun noticesAllowed(c: Context): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

fun ignoringBattery(c: Context): Boolean =
    c.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(c.packageName)

/** Why Start can't be pressed right now, or null when it can. Only a Start button calls the service, so nothing else reads this. */
fun startProblem(kind: TestKind, plugged: List<Plugged>, running: Boolean): String? {
    if (running) return "A test is already running. Stop it before you start another."
    val hackrf = plugged.filter { it.kind == Kind.HACKRF }
    if (hackrf.isEmpty()) return "The HackRF isn't plugged in."
    if (hackrf.none { it.hasPermission }) return "The app isn't allowed to use the HackRF yet. Press Allow under Plugged in."
    if (kind.marauder) {
        val board = plugged.filter { it.kind == Kind.MARAUDER }
        if (board.isEmpty()) return "The Marauder isn't plugged in."
        if (board.none { it.hasPermission }) return "The app isn't allowed to use the Marauder yet. Press Allow under Plugged in."
    }
    return null
}

@Composable
fun RfLabScreen() {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val radios = remember(context) { Radios(context) }
    val prefs = remember(context) { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }
    val owner = LocalLifecycleOwner.current
    val samsung = Build.MANUFACTURER.equals("samsung", ignoreCase = true)

    // In front or not. Everything that refreshes runs only while it is.
    var resumed by remember { mutableStateOf(owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> resumed = true
                Lifecycle.Event.ON_PAUSE -> resumed = false
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }

    // USB attach and detach come from the system, so they are exported. Our own permission answer is only ours.
    val usbTick = remember { mutableIntStateOf(0) }
    DisposableEffect(context) {
        val onSystem = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent?) { usbTick.intValue++ }
        }
        val onOwn = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent?) { usbTick.intValue++ }
        }
        ContextCompat.registerReceiver(
            context, onSystem,
            IntentFilter().apply {
                addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
                addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
            },
            ContextCompat.RECEIVER_EXPORTED,
        )
        ContextCompat.registerReceiver(context, onOwn, IntentFilter(Radios.ACTION_PERMISSION), ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose {
            context.unregisterReceiver(onSystem)
            context.unregisterReceiver(onOwn)
        }
    }

    var plugged by remember { mutableStateOf<List<Plugged>>(emptyList()) }
    var notices by remember { mutableStateOf(noticesAllowed(context)) }
    var batteryFree by remember { mutableStateOf(ignoringBattery(context)) }

    // Every 2 seconds while in front, and again at once after any USB change.
    LaunchedEffect(resumed, usbTick.intValue) {
        if (!resumed) return@LaunchedEffect
        while (true) {
            plugged = radios.list()
            notices = noticesAllowed(context)
            batteryFree = ignoringBattery(context)
            delay(2000)
        }
    }

    // Only the start and end of a test matter here. The running card reads the live numbers itself.
    val runningFlow = remember { RadioService.live.map { it != null && it.ended == Ended.RUNNING }.distinctUntilChanged() }
    val running by runningFlow.collectAsStateWithLifecycle(initialValue = false)
    val keepOnFlow = remember { RadioService.live.map { it != null && it.ended == Ended.RUNNING && it.test == TestKind.A.id }.distinctUntilChanged() }
    val keepOn by keepOnFlow.collectAsStateWithLifecycle(initialValue = false)
    val trouble by RadioService.trouble.collectAsStateWithLifecycle()

    // The screen stays on for test A only.
    DisposableEffect(keepOn) {
        val window = activity?.window
        if (keepOn) window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }

    var entries by remember { mutableStateOf<List<Entry>?>(null) }
    LaunchedEffect(running, resumed) {
        if (!running) entries = loadEntries(context)
    }

    var gpsOn by remember { mutableStateOf(prefs.getBoolean(KEY_GPS, false)) }
    var gpsNote by remember { mutableStateOf("") }
    fun setGps(on: Boolean) {
        gpsOn = on
        prefs.edit().putBoolean(KEY_GPS, on).apply()
    }
    val askLocation = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        val granted = RadioService.allowed(context, Manifest.permission.ACCESS_FINE_LOCATION)
        setGps(granted)
        gpsNote = if (granted) "" else "Precise location wasn't allowed, so GPS stays off."
    }
    val askNotices = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { notices = noticesAllowed(context) }

    val onGps: (Boolean) -> Unit = { want ->
        gpsNote = ""
        when {
            !want -> setGps(false)
            RadioService.allowed(context, Manifest.permission.ACCESS_FINE_LOCATION) -> setGps(true)
            // Android 12 can ignore a request for the precise one alone
            else -> askLocation.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        }
    }
    val onBattery: () -> Unit = {
        runCatching {
            context.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}")))
        }
        Unit
    }
    val onNotices: () -> Unit = { askNotices.launch(Manifest.permission.POST_NOTIFICATIONS) }
    val onAllow: (Plugged) -> Unit = { radios.ask(it.device) }
    val onStart: (TestKind) -> Unit = { kind -> RadioService.start(context, kind, gps = kind.gps && gpsOn) }
    val onStop: () -> Unit = { RadioService.stop(context) }

    val list = entries
    val beforeNeeded = !notices || !batteryFree || samsung

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
            contentPadding = PaddingValues(vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item(key = "header") { Centered { Header() } }
            if (running) item(key = "running") { Centered { RunningCard(onStop = onStop) } }
            trouble?.let { msg -> item(key = "trouble") { Centered { TroubleCard(msg) } } }
            item(key = "plugged") { Centered { PluggedCard(plugged, onAllow = onAllow) } }
            if (beforeNeeded) {
                item(key = "before") {
                    Centered {
                        BeforeCard(notices, batteryFree, samsung, onNotices = onNotices, onBattery = onBattery)
                    }
                }
            }
            item(key = "gps") {
                Centered { GpsCard(on = gpsOn, enabled = !running, note = gpsNote, onChange = onGps) }
            }
            item(key = "tests") { Centered { SectionTitle("Tests") } }
            TestKind.entries.forEach { kind ->
                item(key = "test-${kind.id}") {
                    val latest = list?.firstOrNull { it.journal.test == kind.id }
                    val latestText = when {
                        latest != null -> "Latest result: ${verdictWords(latest.verdict.result)}, ${whenText(latest.journal.startedMs)}."
                        list == null -> "Latest result: loading."
                        else -> "Latest result: no test yet."
                    }
                    Centered {
                        TestCard(kind, latestText, startProblem(kind, plugged, running)) { onStart(kind) }
                    }
                }
            }
            item(key = "results") { Centered { SectionTitle("Results") } }
            when {
                list == null -> item(key = "results-loading") { Centered { Body("Loading results.") } }
                list.isEmpty() -> item(key = "results-empty") { Centered { Body("No test has been saved yet.") } }
                else -> items(list, key = { it.journal.id }) { e ->
                    Centered {
                        ResultCard(
                            e,
                            onShare = { shareReport(context, reportText(e.journal)) },
                            onCopy = { copyReport(context, reportText(e.journal)) },
                        )
                    }
                }
            }
        }
    }
}
