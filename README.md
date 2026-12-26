# Mayhem RX 0.2 • Android Audio extension
Unofficial modifications dated 2026-12-26 for RocketGod-git/mayhem-mobile 0.9.107
https://github.com/RocketGod-git/mayhem-mobile/tree/62962dcb16894976fddf66e43e3dd9d6513c1195
GPLv3. See LICENSE. This kit contains a patch and tests. The build downloads the original source.

## Audio controls
Select the second or third row in Audio. CW and CWR turn a centered carrier into a tone with selectable pitch from 500 to 900 Hz. A carrier 80 Hz above center gives 780 and 620 Hz respectively at the 700 Hz setting. SAM uses a phase-locked carrier for synchronous AM. DSB uses a Costas loop for double-sideband suppressed-carrier signals. Tune both close to center. AMN uses envelope detection with a narrower 5.2 kHz channel. Select any original mode to leave the extension. The dial and bookmarks use AM as the base mode. The extra selection is temporary and is cleared on band changes and receiver reconfiguration.
Play synthetic signal produces local test audio independently of USB input. Mute the live receiver first if connected. Several modes deliberately reproduce the same two reference tones. Preview bypasses the live front-end filter, squelch and meter.

## Build
Run Mayhem RX test build under Actions. The workflow uploads the QA APK to the run. It publishes no release. The runner uses a fresh debug key so later builds may require uninstalling the previous QA build. The package com.rocketgod.mayhem.test is separate from the store app.
For local builds use Bash, Git, JDK 21 and Android SDK 37 with ANDROID_HOME set and licenses accepted. Run bash build.sh. For manual integration use git apply --whitespace=nowarn /path/to/audio.patch on the pinned revision. The patch includes both new source files. Do not add them twice.

## Verification
javac -d out ExtraRx.java Check.java && java -cp out Check
Checks synthetic reference tone recovery at 48000, 50000 and 51200 Hz and preview duration, energy and endpoints. Verified patch application against pinned versions of the modified files. Android compilation, UI, playback and physical SDR reception still require testing. On device check each preview with no USB input, switch modes during playback, then test retuning and sample-rate changes with a known bench signal. Check return to original modes and squelch.

## Third row in 0.2

- PM tracks a slowly drifting carrier and plays the residual phase. Large deviations can wrap.
- FMN uses an 8 kHz channel for low-deviation FM.
- AMW opens the AM channel to 18 kHz. Adjacent stations may bleed through.
- ASK including OOK plays the AC component of envelope changes.
- FSK plays the instantaneous frequency changes as audio.

ASK and FSK are listening aids. They do not recover bits or decode protocols. These are receive-only additions. Live input and preview share the detectors. The previews use clean synthetic samples. The tests cover 30 mode and sample-rate combinations plus ASK and FSK transitions. The upstream Android project is fetched at build time. Edit the patch along with any changes to the two mirrored source files.
