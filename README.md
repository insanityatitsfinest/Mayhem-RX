# Mayhem RX 0.25 • Android Audio extension

## Pager 0.25

Binary lab adds local AES and 3DES decryption. Enter the key and IV/nonce as hex or Base64. Supported modes: AES-128/192/256 CBC, CTR, ECB, GCM, CFB and OFB, plus 3DES-CBC. CBC, ECB and 3DES check PKCS#7 padding and fall back to no padding with a warning when the check fails. GCM encryption requires an explicit nonce. Keys stay in memory and are not included in output. This tool uses a key you supply. It does not recover keys, guess algorithms or decrypt FLEX Secure pages automatically. Secure page bodies stay excluded from IQ archives and JSON exports.

## Devices 0.24

Portrait mode opens the protocol list full-screen. The filtered count updates during search. Includes the 14 decoders from the 0.23 test build.

## Devices 0.23

Adds 14 receive-only decoders using [rtl_433 source](https://github.com/merbanan/rtl_433/tree/72016d76502fa34155f5e4b021cefc83ebc789ef/src/devices) under GPL-2.0-or-later. The exact sources, original credits and license are in the pinned repository. Rebuild with build.sh on Linux with JDK 21, Android SDK 37, Android NDK and GCC installed. Set ANDROID_NDK_HOME to the NDK directory. The native library is built for four Android ABIs. No external decoding server is used.

- Weather and cooking include Vion C6500, Davis Vantage Pro2/Vue and Pro 1, TS-808x, TFA 30.3252 V2 and ThermoMaven WTP.
- Tires include Schrader FSK, solar valve caps and Careud U901-T/M3-B-WI.
- Other devices include Baylan UM-1, Power Smart blinds, Telco awnings, Malibu Surf Band and First Alert OneLink. OneLink is experimental telemetry only. Never rely on this app for smoke or carbon monoxide warnings.

Frequency hints are variant-specific. Reception depends on tuning, signal quality and channel bandwidth. The Davis decoder can read packets on the current channel and does not follow a hopping sequence. A matching checksum or repeated message does not guarantee accuracy. NativeCheck tests input bounds and zero data for all 14, and positive and damaged frames for all 14. No live RF validation is implied.

## Devices 0.22

Seven additional sensor decoders in SensorExtras.kt, adapted from [rtl_433](https://github.com/merbanan/rtl_433/tree/master/src/devices) under GPL-2.0-or-later. Includes Fine Offset WN35, Ecowitt LDS01, Heatmiser PRT-W, King Height 5107WIFI, Baldr HCS706, Forever Young RTH11 and Atlantic HP 270 CH. The RTH11 requires complete frames. The listed bands are hints. Select the frequency of your sensor variant. Synthetic checks do not establish RF range.

## Devices 0.21

The sensor integrity count is per completed pulse train across the wide and narrow detectors. A train counts once only if an enabled decoder failed an integrity check and no enabled decoder emitted a result. Noise can trigger this check. Channel openings, protocol matches and distinct devices are separate counts. Queue warnings count discarded worker tasks, including non-sensor work.

## Pager 0.20

Binary lab starts in Detect mode. Four or more 21-bit groups suggest FLEX. Short groups ask for a choice. Explicit overrides stay available. The final message card now handles exact word boundaries and partial-word fill between fragments. Logs distinguish full S8, first-only and unmatched checks. Unknown data is not proof of encryption. Synthetic regression vectors in checks/flex20.tsv contain no recordings.

## Pager 0.19

POCSAG function 0 now allows a 7-bit reading when a long clean message passes strict character checks. LAB → POCSAG can reinterpret earlier numeric displays. Keep spaces and digits intact. Tap a final FLEX binary card with logging on to inspect matching fragments as a group. A first-fragment-only check leaves the joined bytes provisional.

## Pager 0.18

Open Pagers → LOG → LAB for local hex, Base64 and complete 8-bit FLEX data words. Sample demonstrates text and the hex view. Open IQ ZIP replays the recorded channel from a Mayhem archive without adding records to the live feed. Format guide searches local descriptions. Final BIN rows in LOG also show the lab view. Signature scores are evidence categories, never probabilities. ZIP previews read the first entry only.

## Pager 0.17

Open LOG and tap the final BIN row to assemble matching 8-bit fragments in the snapshot. Export all matching fragments together for the same analysis. Up to 12 fragments within 240 seconds are considered. S8 mismatches remain provisional. Decoding supports bounded gzip and zlib text, ZIP/PNG/PDF signature hints and eight-entry weather phrase tables. No automatic decryption.

## Pager 0.16

S24 Ultra and other Android USB hosts need no root. In multi-channel Pagers open LOG → IQ. Arm for issues or the next page. Leave logging enabled. Return to IQ to replay the captured channel or save a private ZIP. Disarm and erase releases the clip. Capture is optional and retains the latest 32 MB of unsigned interleaved IQ until one trigger, about 4.17 seconds at 3.84 MS/s. A retune resets the buffer. Replay may miss earlier sync or fragments. The archive contains the entire received span, including unrelated signals, plus page contents and radio settings. Only capture authorized signals.

## Pager 0.15

The live FLEX receiver checks up to two uncertain payload words against BCH and K. A unique match is a candidate and can still be wrong. Original radio words remain available in LOG. Weather bundles now show each station separately with estimated temperatures and relative forecast days.

## Pager 0.14

Open Pagers → LOG in either receive mode. Both modes keep a rolling in-memory list of 300 decoded events before repeat suppression and feed filtering. Pause stops new entries. Refresh updates the review snapshot. Clear in LOG empties this list independently of the visible feed. Closing the process loses unsaved samples.

Review a row, check its box and tap Save JSON. Use Issues for a quick subset or Show all to include nearby good repeats. Export defaults to metadata and per-file pager aliases. Include message contents adds original text, conversion results, frame details and available payload codewords. Those fields can reveal private messages. Only include records you have permission to share. The export excludes secure page bodies. Save locally with the Android file picker. Nothing is uploaded automatically.

For FLEX alpha and binary pages the diagnostic string contains the received 32-bit header and message words before BCH correction, followed by slash-separated correction counts, soft recovery or lost status. K covers alpha after recovery and binary fragments including fill. Tap BIN for fragment details and, for aligned single messages with 8-bit units, payload length and S8 status. Packed bytes retain the original fill. POCSAG logs message words only. Traces are bounded for long records. A diagnostic log contains no IQ recording and cannot restore transmissions that never synchronized.

TUNE offers US band scans in multi mode and 79 individual channel presets in single mode, based on [47 CFR 22.531](https://www.law.cornell.edu/cfr/text/47/22.531) and [47 CFR 90.493](https://www.law.cornell.edu/cfr/text/47/90.493). Local activity varies. Starting a band scan clears prior pins. The standard rates run automatically when their protocol is enabled. A session-only extra POCSAG lane accepts 400–4800 baud. Blank or a standard rate disables the extra lane. The custom lane is experimental. FLEX reads the synchronization mode to choose 1600 or 3200 symbols/s with two or four levels.

**Pager 0.13** — Both receiver modes display recognized forecasts directly. Use Show original for the raw payload. Readable partials start enabled, with an unverified label for damaged reports. FLEX checks a single lost alpha word against the page checksum and accepts only a unique three-bit candidate under that error model. Multiple possible corrections stay unresolved. Consecutive identical verified fragments no longer duplicate the text.

**Pager 0.12** — Ambient weather reports appear in the multi-channel feed and DECODE. Temperatures, local weekday and weather symbols use the [published datacast analysis](https://emergencyradio.org/blog/decoding-the-ghost-weather-network/). Cold-weather values extrapolate a summer calibration. Some icons and extra fields remain unknown. Tap for the original. These are received reports and may be old.

**Pager 0.11** — Multi-channel Pagers → DECODE accepts pasted hex, byte-aligned binary digits, Base64, Base64url, Ascii85 or space-separated six-digit FLEX words. Under ALL tap a BIN or ALPHA card to inspect its original and conversion. FLEX tests low-bit-first packed bytes and 7-bit characters, ignoring trailing zero padding for text candidates. UTF-8 and BOM-marked UTF-16 are supported. These are possible interpretations, with no proprietary decoding, decryption or automatic reconstruction of missing data.

**Pager 0.10** — In the multi-channel feed, TEXT starts with complete, likely readable messages. Enable PARTIAL to include damaged text. ALL keeps numeric pages and summarizes binary or unusual data. Tap a card to see and copy the original. Readability is a heuristic. No missing words are guessed.

**Pager 0.9** — Tap a message in either receiver to read, select or copy it while new pages arrive. PARTIAL means reception was incomplete. Question marks can indicate damaged characters. FLEX waits from the latest fragment and retains readable portions. POCSAG preserves alignment across missing words and supports longer pages. The build applies pager.patch and adds PagerText.java. PagerCheck.java exercises synthetic character recovery.
 
[Full coverage checklist](COVERAGE.md) • [HackRF field guide](RECEIVER-GUIDE.md) • [Optional local WSJT-X helper](desktop/README.md)
 
**Start here** — Tap **Find** in the bottom bar. Search by activity or protocol, such as weather, IQ, FT8, 16-QAM or Morse. Star a result to pin it, or choose Recent for the last eight destinations. Tap Browse in Audio to see the extended modes. Customize bottom bar moved inside Find. Android Back dismisses the finder while the current receiver keeps running.

Unofficial modifications dated 2026-12-26 for RocketGod-git/mayhem-mobile 0.9.107
https://github.com/RocketGod-git/mayhem-mobile/tree/62962dcb16894976fddf66e43e3dd9d6513c1195
GPLv3. See LICENSE. This kit contains a patch and tests. The build downloads the original source.

## Audio controls
In Audio, tap Browse and choose a mode. CW and CWR turn a centered carrier into a tone with selectable pitch from 500 to 900 Hz. A carrier 80 Hz above center gives 780 and 620 Hz respectively at the 700 Hz setting. SAM uses a phase-locked carrier for synchronous AM. DSB uses a Costas loop for double-sideband suppressed-carrier signals. Tune both close to center. AMN uses envelope detection with a narrower 5.2 kHz channel. Select any original mode to leave the extension. Bookmarks use WFM for MPX and AM for other extensions. The extra selection is temporary and is cleared on band changes and receiver reconfiguration.
Play synthetic signal produces local test audio independently of USB input. Mute the live receiver first if connected. Several modes deliberately reproduce the same two reference tones. Preview bypasses the live front-end filter, squelch and meter.

## Build
Mayhem RX 0.11 starts a separate install under com.rocketgod.mayhem.rx (version code 111). Keep earlier Mayhem Test installs if you need their data. Only the locally release-signed APK is for regular use. Actions artifacts use disposable QA certificates and cannot update a release install.

### Release updates

Keep the package ID and increase VERSION_CODE in build.sh on each release. Keep the original signing key and password private, outside the checkout. Never regenerate them for an update. Use JDK 21 and Google's com.android.tools.build:apksig:8.7.3. Check the QA APK SHA-256 against the build log, then run the local signer. Substitute the matching version and file paths.

```sh
java -cp /path/to/apksig.jar checks/SignRx.java qa/Mayhem-RX-0.11.apk Mayhem-RX-0.11.apk /private/Mayhem-RX-release.p12 /private/Mayhem-RX-keystore-password.txt
```

The signer checks the release certificate fingerprint and verifies APK signature schemes v2 and v3. Deliver only the output APK. The Android signing certificate SHA-256 is 5399a81c3fa737d491ad920e3816233360bfce0ad4dc0b77cbce728fc99fbeaf.

For local builds use Bash, Git, JDK 21 and Android SDK 37 with ANDROID_HOME set and licenses accepted. Run bash build.sh. For manual integration use git apply --whitespace=nowarn /path/to/audio.patch on the pinned revision. The patch includes both new source files. Do not add them twice.

## Verification
javac -d out ExtraRx.java Check.java && java -cp out Check
Checks synthetic reference tone recovery at 48000, 50000 and 51200 Hz and preview duration, energy and endpoints. Verified patch application against pinned versions of the modified files. Android compilation, UI, playback and physical SDR reception still require testing. On device check each preview with no USB input, switch modes during playback, then test retuning and sample-rate changes with a known bench signal. Check return to original modes and squelch.

## Analog group

- PM tracks a slowly drifting carrier and plays the residual phase. Large deviations can wrap.
- FMN uses an 8 kHz channel for low-deviation FM.
- AMW opens the AM channel to 18 kHz. Adjacent stations may bleed through.
- ASK including OOK plays the AC component of envelope changes.
- FSK plays the instantaneous frequency changes as audio.

The Analog group’s ASK and FSK are listening aids. They do not recover bits or decode protocols. These are receive-only additions. Live input and preview share the detectors. The previews use clean synthetic samples. The tests cover 30 mode and sample-rate combinations plus ASK and FSK transitions. The upstream Android project is fetched at build time. Edit the patch along with any changes to the two mirrored source files.

## 0.3 additions

The five stock Audio modes remain available. Browse includes 50 extra settings grouped by purpose.

- Hi-Fi includes SAU and SAL for synchronous AM with sideband selection, USN and LSN for narrow SSB, and MPX for 19 kHz pilot-based FM stereo. MPX uses 75 µs de-emphasis and blends to mono on a weak pilot. USB stereo output is the target. Network drift correction uses mono. Try the left/right preview on headphones.
- PSK includes BPSK, QPSK and differential two-, four- and eight-phase detectors.
- Keying includes OOK, binary FSK, 4-FSK, 8-FSK and MSK. MSK uses a frequency discriminator with symbol integration. Tune to the center. FSK4 and FSK8 assume 1200 and 600 Hz spacing respectively.
- The digital groups display 32 recent raw symbol decisions. Choose 300, 600, 1200 or 2400 baud. Eight candidate sampling phases track symbol boundaries. Noise can produce random symbols. Phase ambiguity, carrier error, unbalanced OOK, fading and clock mismatch can corrupt decisions. No protocol framing, error correction or message decoding. The synthetic audio demo uses a fixed 1200 baud.

Check.java also tests stereo channel separation in both directions, upper and lower sideband rejection and symbol recovery at all four baud rates. All tests use synthetic baseband, without the Android radio front end. Verify real hardware separately.

## Read and radio health in 0.4

The Read group uses live filtered IQ. MORSE recognizes letters and digits at a selected speed (WPM). RTTY uses ITA2 with letters/figures shift, ASCII expects 7N1. Select the bit rate and reverse polarity if needed. These text readers assume a centered, clean signal. FAX displays the last 240 lines of a manually timed weather chart at 512 pixels per line. Use the published RF center directly, 120 lines/minute initially. HELL displays Feld Hell as a double printed strip. Both raster modes start at an arbitrary horizontal or vertical phase. There is no automatic phasing or slant correction. Sample buttons are separate audio demonstrations and do not feed the live readout.

Tap the sample rate in Audio for estimated signed 8-bit complex IQ storage and navigation tips. Android 10+ also reports OS thermal status, without root. The existing Capture tool records raw samples separately. A recording preserves the signal within the sampled passband, including any encrypted waveform. It does not supply keys, reconstruct dropped samples or identify arbitrary data. Only record signals you are authorized to collect.

## 0.5 multilevel modes and Capture

Multi adds raw decisions for 4-ASK and 8-ASK with equally spaced amplitudes starting at zero, π/4 differential QPSK, differential 16-PSK and rectangular 16-QAM. The last two display hexadecimal symbols. QAM expects baseband aligned with the I/Q axes and repeated outer constellation points for scaling. No equalizer, packet framing or channel coding is implied. These experimental modes are tested with ideal waveforms.

Capture offers compatible sample rates in MS/s, an estimate of remaining time, a low-space guard and a stop on retune or rate changes while the Capture panel is open. The estimate leaves 256 MB free and assumes no other writes. The recording path is unchanged. Monitor dropped buffers and check the saved file. A larger rate costs storage and can increase drops. Start with a short test.

## 0.6 carrier recovery

[Receiver field guide and detector benchmarks](RECEIVER-GUIDE.md)

Added a fourth-harmonic acquisition stage and a decision-directed carrier loop for the experimental square 16-QAM detector. The D16 path now tracks residual rotation. ASK4/8 integrate complex samples before measuring amplitude. Bench.java measures synthetic symbol agreement with a fixed seed. Run with javac -d out ExtraRx.java Bench.java followed by java -cp out Bench. The separate inventory workflow lists potential upstream source files for manual review only.

## 0.7 additional receiver profiles

- Pulse adds 4-PAM, absolute 8-PSK, half-symbol offset QPSK and two discriminator-based Gaussian FSK/MSK monitors. These monitors assume centered baseband and use smoothing and symbol integration. They are not maximum-likelihood sequence decoders.
- Grid adds 16-APSK (4+12 points with zero ring offsets and 2.85 radius ratio) and rectangular 32/64/128/256-QAM. Two hexadecimal digits per grid decision. The extended grid modes require aligned axes, stable gain and outer levels. The 32/128 modes are rectangular, not cross constellations. No DVB frame decoder is implied.
- Signals adds independent-sideband audio on a stereo USB receiver, FM DTMF, CCIR and ZVEI-1 five-tone symbol readers and WWV subcarrier pulse classification. WWV shows binary decisions and markers, not a validated UTC timestamp. CCIR and ZVEI-1 output raw tone labels with no address interpretation. Tone frequencies checked against the [multimon-ng project](https://github.com/EliasOenal/multimon-ng). WWV reference from [NIST](https://www.nist.gov/pml/time-and-frequency-division/time-distribution/radio-station-wwv/wwv-and-wwvh-digital-time-code).
