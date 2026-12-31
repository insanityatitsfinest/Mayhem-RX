package com.rflab.radio.service

import android.Manifest
import android.annotation.SuppressLint
import android.app.*
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.*
import com.rflab.radio.MainActivity
import com.rflab.radio.R
import com.rflab.radio.core.Fix
import com.rflab.radio.core.RadioConfig
import com.rflab.radio.rec.Recorder
import com.rflab.radio.test.*
import com.rflab.radio.usb.Kind
import com.rflab.radio.usb.Plugged
import com.rflab.radio.usb.Radios
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

/**
 * Keeps a test going while the screen is off or another app is in front. It only starts from [start], which only a Start button calls: never by itself
 * after Android ended it, and never because a radio was plugged in.
 */
class RadioService : Service() {
    private var run: TestRun? = null
    private var wake: PowerManager.WakeLock? = null
    private var gps: LocationManager? = null
    // Not a lambda: on Android 10 the other three have no body of their own, and calling one would crash the app
    private val onFix = object : LocationListener {
        override fun onLocationChanged(l: Location) {
            run?.onFix(Fix(l.latitude, l.longitude, if (l.hasAccuracy()) l.accuracy else 1e6f, l.time, System.nanoTime() - (SystemClock.elapsedRealtimeNanos() - l.elapsedRealtimeNanos)))
        }
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
        @Deprecated("Only Android 10 calls it")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
    }

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        if (i?.action == STOP) {
            run?.stop() ?: stopSelf()
            return START_NOT_STICKY
        }
        if (run != null) return START_NOT_STICKY
        val kind = TestKind.of(i?.getStringExtra(EXTRA_TEST).orEmpty())
        val gpsOn = kind?.gps == true && i?.getBooleanExtra(EXTRA_GPS, false) == true && allowed(this, Manifest.permission.ACCESS_FINE_LOCATION)
        try {
            notice(if (kind == null) "Stopping" else "Starting test ${kind.id}", gpsOn, first = true)
        } catch (e: Exception) {                // Android refused: it says so by throwing
            _live.value = null
            _trouble.value = "Android didn't let the test run in the background. Open the app, unlock the phone and press Start again."
            stopSelf()
            return START_NOT_STICKY
        }
        if (kind == null) { leave(); return START_NOT_STICKY }
        begin(kind, gpsOn)
        return START_NOT_STICKY
    }

    @SuppressLint("MissingPermission")
    private fun begin(kind: TestKind, gpsOn: Boolean) {
        _trouble.value = null
        val radios = Radios(this)
        val started = System.currentTimeMillis()
        val first = Journal(
            id = "$started", test = kind.id, startedMs = started, phone = "${Build.MANUFACTURER} ${Build.MODEL}", android = Build.VERSION.RELEASE,
            app = packageManager.getPackageInfo(packageName, 0).versionName.orEmpty(), gpsOn = gpsOn,
        )
        val recorder = Recorder(File(getExternalFilesDir(null) ?: filesDir, "recordings"), File(filesDir, "tracks"))
        val r = TestRun(
            kind, first, RadioConfig(freqHz = 100_000_000),
            hackrf = { door(radios, Kind.HACKRF, "HackRF") { radios.openHackRf(it) } },
            marauder = { door(radios, Kind.MARAUDER, "Marauder") { radios.openMarauder(it) } },
            recorder = recorder, phone = ::phone, now = SystemClock::elapsedRealtime,
        )
        run = r
        _live.value = first
        Journals.save(this, first)
        wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "rflab:test").apply { setReferenceCounted(false); acquire((kind.minutes + 10) * 60_000L) }
        if (gpsOn) runCatching {
            gps = getSystemService(LocationManager::class.java)
            gps?.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, onFix, Looper.getMainLooper())
        }
        r.start()
        Thread({ watch(r, kind, gpsOn) }, "test").start()
    }

    /** The test's own thread, until it is over. */
    private fun watch(r: TestRun, kind: TestKind, gpsOn: Boolean) {
        var n = 0
        try {
            while (r.beat()) {
                val j = r.snapshot()
                _live.value = j
                if (n % 10 == 0) Journals.save(this, j)
                if (n % 15 == 0) runCatching { notice(line(j, kind), gpsOn) }
                n++
                Thread.sleep(1000)
            }
        } catch (e: Exception) {
            r.fail("The app had a problem: ${e.javaClass.simpleName}.")
        }
        val end = r.finish()
        Journals.save(this, end)
        // Only now: until everything is let go of, another Start would do nothing
        Handler(Looper.getMainLooper()).post {
            leave()
            if (end.ended == Ended.FAILED) _trouble.value = "Test ${kind.id} ended. ${end.why}"
            _live.value = end
        }
    }

    private fun line(j: Journal, kind: TestKind): String {
        val left = maxOf(0, kind.minutes - j.seconds / 60)
        return if (j.seconds == 0) "Waiting for the HackRF" else if (!j.hackrfOn) "The HackRF dropped off, trying again" else "Recording, $left min left"
    }

    /** Lets go of everything. */
    private fun leave() {
        run = null
        gps?.removeUpdates(onFix)
        gps = null
        wake?.let { if (it.isHeld) it.release() }
        wake = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        run?.fail("Android ended the test's service.")          // the watching thread writes the last lines
        gps?.removeUpdates(onFix)
        wake?.let { if (it.isHeld) it.release() }
        super.onDestroy()
    }

    private fun notice(text: String, gpsOn: Boolean, first: Boolean = false) {
        val m = getSystemService(NotificationManager::class.java)
        m.createNotificationChannel(NotificationChannel("run", "Test running", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1, Intent(this, RadioService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, "run").setSmallIcon(R.drawable.ic_note).setContentTitle("RF Lab").setContentText(text).setContentIntent(open)
            .setOngoing(true).setOnlyAlertOnce(true).addAction(Notification.Action.Builder(null, "Stop", stop).build())
            .apply { if (Build.VERSION.SDK_INT >= 31) setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE) }.build()
        if (first) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE or if (gpsOn) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0)
        else if (run != null) m.notify(1, n)
    }

    private fun phone(): Phone {
        val b = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val scale = b?.getIntExtra(BatteryManager.EXTRA_SCALE, 100)?.takeIf { it > 0 } ?: 100
        return Phone(
            screenOn = getSystemService(PowerManager::class.java).isInteractive,
            battery = (b?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1).let { if (it < 0) -1 else it * 100 / scale },
            charging = (b?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0,
            tempC = (b?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10.0,
            sleptMs = SystemClock.elapsedRealtime() - SystemClock.uptimeMillis(),
        )
    }

    companion object {
        private const val STOP = "stop"
        private const val EXTRA_TEST = "test"
        private const val EXTRA_GPS = "gps"
        private val _live = MutableStateFlow<Journal?>(null)
        private val _trouble = MutableStateFlow<String?>(null)
        /** The test that is running, or the last one this app ran since it was opened. */
        val live: StateFlow<Journal?> = _live
        /** Why the last Start didn't work, or null. */
        val trouble: StateFlow<String?> = _trouble

        /** Only a Start button may call this, with the app in front. */
        fun start(c: Context, kind: TestKind, gps: Boolean) {
            runCatching { c.startForegroundService(Intent(c, RadioService::class.java).putExtra(EXTRA_TEST, kind.id).putExtra(EXTRA_GPS, gps)) }
                .onFailure { _trouble.value = "Android didn't let the test start. Unlock the phone and press Start again." }
        }

        fun stop(c: Context) { runCatching { c.startService(Intent(c, RadioService::class.java).setAction(STOP)) } }

        fun allowed(c: Context, permission: String) = c.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

        private fun <T> door(radios: Radios, kind: Kind, name: String, open: (android.hardware.usb.UsbDevice) -> T?): Door<T> {
            val here: List<Plugged> = radios.list().filter { it.kind == kind }
            val p = here.firstOrNull { it.hasPermission } ?: here.firstOrNull() ?: return Door.Shut("The $name isn't plugged in.")
            if (!p.hasPermission) return Door.Shut("The app isn't allowed to use the $name. Open the app and press Allow.")
            return open(p.device)?.let { Door.Open(it) } ?: Door.Shut("The $name couldn't be opened. Unplug it and plug it back in.")
        }
    }
}
