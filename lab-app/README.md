# RF Lab

A small Android app that only listens. This is a test version: it finds out whether a phone can keep a HackRF, and a HackRF with an ESP32 Marauder,
recording for an hour with the screen off. No root needed. Android 10 or newer.

- It never transmits. There is no code for it, and the HackRF's amplifier and antenna power are always set to off.
- The Marauder is only ever told `help`, `sniffbeacon`, `channel` and `stopscan`.
- Only a Start button turns a radio on. Plugging one in opens the app and nothing more.
- It has no internet permission. GPS is off until you turn it on, and places stay in the app's private storage.

## Tests

| Test | Setup | Passes when |
|---|---|---|
| A | HackRF straight into the phone, screen on, 10 minutes | No samples were lost |
| B | The same, screen off, 60 minutes | Still recording at the end, at most one short gap in every 10 minutes |
| C | HackRF and Marauder on a powered hub, screen off, 60 minutes | The same as B, and neither radio dropped off |

The report gives the numbers behind the result. It holds no place and no serial number.

Recordings are signed 8-bit I/Q (`.cs8`) with a SigMF-like `.json` beside each. A test keeps the last two minutes or so, up to 480 MB, in
`Android/data/com.rflab.radio/files/recordings`. Uninstalling the app deletes them.

## Building

`./gradlew :app:testDebugUnitTest :app:assembleRelease` with JDK 21 and the Android SDK. The APK is signed with the building computer's debug key,
so an APK from another computer can't update it: uninstall first.

## Where things are

`usb/` finds and drives the HackRF, `marauder/` the Marauder, `rec/` writes recordings and the track, `test/` runs and judges a test (plain Kotlin, tested
on a PC), `service/` keeps it going with the screen off, `ui/` is the one screen.
