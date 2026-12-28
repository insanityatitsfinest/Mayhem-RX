# Mayhem RX 0.8 | HackRF receiver field guide

This guide covers the [Android extension](https://github.com/insanityatitsfinest/Mayhem-RX) built against [Mayhem Mobile 0.9.107](https://github.com/RocketGod-git/mayhem-mobile/tree/62962dcb16894976fddf66e43e3dd9d6513c1195). The build downloads that revision, applies the patch and compiles the QA variant. The original app and web, iOS and desktop distributions remain separate. Status labels distinguish implemented functions, upstream claims and future work. No field-performance claims are based on the phone or a live radio.

## What can be captured

A receiver can preserve a waveform it cannot interpret. Think of the output as four separate deliverables.

| Output | Example | What it establishes |
|---|---|---|
| Sampled waveform | Capture .c8 with metadata | A time-limited record inside the tuned passband, subject to noise, clipping and sample loss |
| Demodulated audio | FM, AM, sideband | A changing voltage suitable for listening or further processing |
| Symbol decisions | 4-FSK, QPSK, 16-QAM | A hypothesis about the transmitted symbols under specific settings. Noise produces symbols too |
| Application result | RDS station label, weather chart, decoded amateur text | A protocol-specific result. Validate with framing, checksums or known reference material when available |

Modulation alone cannot establish the encoding, error-correction scheme, interleaver, frame format, codec or message semantics. An encrypted payload remains ciphertext even after perfect symbol recovery. For signals you have permission to record, Capture works independently of payload encryption. Use the system owner's documented receiver with authorized credentials where protected content must be read. The extension adds no key recovery, automatic decryption or collection service. Binary lab can decrypt a payload only when you supply the key and mode.

## Hardware envelope

| Property | HackRF One | HackRF Pro |
|---|---|---|
| Published operating range | 1 MHz–6 GHz | 100 kHz–6 GHz |
| Maximum complex sample rate | 20 MS/s | 20 MS/s |
| Ordinary raw format considered here | 8-bit I + 8-bit Q | 8-bit I + 8-bit Q |
| Duplex | Half | Half |

[One specifications](https://hackrf.readthedocs.io/en/stable/hackrf_one.html) · [Pro specifications](https://hackrf.readthedocs.io/en/latest/hackrf_pro.html) · [Android radio limits](https://github.com/RocketGod-git/mayhem-mobile/blob/62962dcb16894976fddf66e43e3dd9d6513c1195/app/src/main/java/com/rocketgod/mayhem/core/Radio.kt)

The app uses a 1 MHz minimum local oscillator for the HackRF driver. Do not assume the full Pro range is exposed. The published Pro tuning extremes are different from its rated operating range. A PortaPack must expose the radio in HackRF mode. The phone's built-in cellular and Wi-Fi chips are not substitutes for the USB SDR.

At 20 MS/s an ideal complex baseband covers 20 MHz total, roughly 10 MHz on each side. Filter roll-off, edge noise and a central DC artifact reduce useful coverage. Roughly 300 ideal non-overlapping windows would be needed to cover the One's 5,999 MHz tuning range once. Overlap, dwell and retuning increase that count or the elapsed time. A sweep collects different frequencies at different times. It can miss brief events. A continuous signal wider than the captured window cannot be reconstructed by stitching unrelated times together. One receiver can channelize several signals inside a window if processing and storage keep up.

The [HackRF sampling guide](https://hackrf.readthedocs.io/en/latest/sampling_rate.html) advises against sampling below 8 MS/s on the One because of converter and analog filter limitations. For a narrow channel prefer a higher supported input rate followed by digital filtering and decimation when throughput allows. The app's narrow presets can suffer aliasing. Its displayed rate alone does not prove the USB link sustained it. For the One, the published maximum input is −5 dBm. Keep transmitting antennas and direct transmitter outputs away from the receiver. Check the exact hardware manual before powering an active antenna or external amplifier.

## OnePlus 8 Pro setup and verification

1. Use a data-capable OTG connection. Grant the app Android USB permission. If the radio resets on load, compare a powered USB hub and a short cable. Keep external antenna power off unless the connected equipment requires and supports it.
2. Test a known strong public FM station with WFM. Compare MPX in headphones. Its preview sends the left tone first and the right tone second. If live audio is mono, check pilot presence, reception and the audio route.
3. In Capture, start with a short recording at 15.36 MS/s if supported. Check the dropped-buffer count, thermal indication in Audio, storage and whether the radio disconnects. Compare 19.2 MS/s only after the first run is clean. If the phone cannot keep up, lower the rate and compare for unwanted alias images.
4. For a test lasting 10 seconds, divide actual .c8 bytes by twice the sample rate to estimate recorded seconds. Keep the matching .txt file. Compare with elapsed wall time. A good match still cannot prove that no short gap occurred.
5. Verify a known public time or broadcast reference before relying on a narrow detector. Correct frequency offset, choose the mode and set speed. Compare nominal and reversed polarity. If a mode emits random symbols with no signal, increase squelch and confirm framing independently.
6. Repeat with the phone warm for at least 10 minutes. Check whether sample drops, throttling or audible gaps increase. The app reports the Android OS thermal severity, not a measured SDR temperature. Do not disable phone thermal protection.

Root is unnecessary for Android USB Host, app-scoped storage, sample processing or the thermal indicator. A rooted phone can help diagnose device-specific USB disconnects through kernel logs if those logs are restricted. No privileged shell, SELinux change or root grant is needed by the extension. See [Android USB Host](https://developer.android.com/develop/connectivity/usb/host) and [PowerManager](https://developer.android.com/reference/android/os/PowerManager#getCurrentThermalStatus()).

## Recording budget

Each complex sample uses two bytes. Decimal units below exclude filesystem overhead, metadata and any dropped buffers. The last row is the hardware ceiling, outside the five choices offered by this Capture panel.

| MS/s | MB/s | GB/min | GB/10 min |
|---:|---:|---:|---:|
| 1.92 | 3.84 | 0.2304 | 2.304 |
| 3.84 | 7.68 | 0.4608 | 4.608 |
| 7.68 | 15.36 | 0.9216 | 9.216 |
| 15.36 | 30.72 | 1.8432 | 18.432 |
| 19.20 | 38.40 | 2.3040 | 23.040 |
| 20.00 | 40.00 | 2.4000 | 24.000 |

[Capture writer](https://github.com/RocketGod-git/mayhem-mobile/blob/62962dcb16894976fddf66e43e3dd9d6513c1195/app/src/main/java/com/rocketgod/mayhem/core/apps/IqRecorder.kt) uses a 64-buffer queue and a separate writer. Queue overflow drops buffers. The sidecar holds center frequency, sample rate and format without per-gap timestamps. Version 0.5 checks remaining space about once per second while Capture is displayed and tries to stop on a tune or rate change. Keep the panel open. Check phone storage separately for long sessions. Use Share for your own recordings only. A paired .txt file is not a [SigMF](https://github.com/sigmf/SigMF) metadata file.

## New Audio selections

The original WFM, NFM, AM, USB and LSB controls remain at the top. Tap Browse to search the extended modes. Use Find from the main bottom bar to jump between apps and modes. Star a tool to pin it. The active receiver changes only on selection. Extended settings are session-based. Bookmarks use the underlying AM or WFM channel. Synthetic audio previews are separate from live text and image processing.

| Group | Choices | Output and assumptions |
|---|---|---|
| Voice | CW, CWR, SAM, DSB, AMN | Morse beat tones with 500–900 Hz pitch, phase-locked AM, suppressed-carrier audio and narrow AM |
| Analog | PM, FMN, AMW, ASK, FSK | Phase, low-deviation FM, wide AM and two audio monitors. These ASK and FSK buttons do not parse bits |
| Hi-Fi | SAU, SAL, USN, LSN, MPX | Synchronous AM with sideband choice, narrow SSB, and stereo FM with 75 µs de-emphasis and pilot-dependent mono fallback |
| PSK | BPSK, QPSK, DBPSK, DQPSK, D8PSK | Polarity, quadrants and differential phase steps. Frequency offset and phase ambiguity matter |
| Keying | OOK, FSK2, FSK4, FSK8, MSK | Balanced OOK, centered frequency slicing and MSK discriminator. Assumed 4-FSK spacing 1,200 Hz and 8-FSK spacing 600 Hz |
| Multi | ASK4, ASK8, PI4, D16, QAM16 | Evenly spaced amplitude levels, π/4-DQPSK, differential 16-PSK and rectangular 16-QAM. QAM needs aligned axes and observed outer levels |
| Read | MORSE, RTTY, ASCII, FAX, HELL | Timed letters and digits, ITA2, 7N1 text, rolling weather charts, Feld Hell prints |

Raw digital modes have four symbol rates from 300 through 2,400 Bd. Symbol labels are detector decisions rather than protocol-defined Gray mapping. There is no automatic equalizer, arbitrary baud search or frame validation in this panel. A 16-QAM slicer cannot receive an entire OFDM broadcast by itself.

### Getting a readable result

- **Morse** — tune directly to the keyed carrier and choose the closest speed. This amplitude timing reader assumes regular spacing. It recognizes letters and numbers. [ITU-R M.1677](https://www.itu.int/rec/R-REC-M.1677/en)
- **RTTY** — center between the two tones and select the rate, initially 45.45 Bd for a matching amateur test signal. Try Reverse if symbols are inverted. The reader handles the ITA2 letters and figures shifts. **ASCII** expects seven data bits, no parity and one stop bit. [ITA2 reference](https://www.itu.int/rec/T-REC-S.1/en)
- **FAX** — use the published RF center frequency directly in this IQ detector. Much conventional USB audio advice subtracts 1.9 kHz to create an audio center tone. Applying that correction again here miscenters the detector. Select the scheduled line rate, often 120 lines per minute. The 512 × 240 viewport rolls after two minutes at 120 lines/minute. Charts can wrap because alignment is manual. [Weather Service radiofax conventions](https://www.weather.gov/marine/faq) · [Pacific schedule](https://ocean.weather.gov/shtml/pacsch.php)
- **HELL** — center on a keyed Feld Hell carrier. The double print is meant for visual reading. Its raster can split characters vertically. [FLDIGI manual](https://www.w1hkj.org/files/fldigi/fldigi_help.pdf)

## Existing protocol coverage

The [upstream README](https://github.com/RocketGod-git/mayhem-mobile/blob/62962dcb16894976fddf66e43e3dd9d6513c1195/README.md) and Android source describe these families. They are inherited features. A listing is not a field test, an active transmission schedule, a guarantee for every variant or a claim of access to private payloads.

| Area | Existing examples | Where to look |
|---|---|---|
| Broadcast | RDS, HD Radio, ATSC program data and pictures | Audio, HD Radio, TV |
| Weather | SAME alerts, radiosondes, APT and LRPT decoders where suitable signals or test recordings exist | Audio, Weather Balloons, Satellites |
| Amateur | RTTY, PSK31, FT8, JS8, APRS, SSTV, DMR | Ham Radio, Ham Map, JS8 |
| Public position broadcasts | ADS-B, UAT, AIS | Flights, Flight UAT, Ships |
| Owned sensors | Temperature, humidity, rain, weather stations and other device families | Devices and its existing protocol list |
| Measurement | Spectrum, waterfall, burst inspection, eye display, sweep and capture | Analyze and Tools |

The upstream description counts 379 rtl_433 device protocols. The [Android registry](https://github.com/RocketGod-git/mayhem-mobile/blob/62962dcb16894976fddf66e43e3dd9d6513c1195/app/src/main/java/com/rocketgod/mayhem/core/r433/Registry.kt) combines decoder groups. This is a pinned port, not a continuously updated copy of [rtl_433](https://github.com/merbanan/rtl_433). Device decoders, radio standards, audio profiles and apps overlap. Adding their counts together would inflate the number of supported protocols.

## Beyond this build

| Candidate | Additional work required | Acceptance test |
|---|---|---|
| WSPR, FT4, Q65 and MSK144 | Time alignment, narrowband search, coding, reference comparisons with [WSJT-X](https://wsjt.sourceforge.io/wsjtx-main_en.html) | Correct known messages at several noise levels, reject empty recordings |
| Olivia, Contestia, Thor and MFSK text | Tone synchronization, deinterleaving, coding and text mapping against [FLDIGI](https://www.w1hkj.org/files/fldigi/fldigi_help.pdf) | Compare complete text and character error rates |
| DAB/DAB+ and Digital Radio Mondiale | OFDM timing, carrier correction, service tables, FEC and codec integration. See [welle.io](https://github.com/AlbrechtL/welle.io) and [SDRangel](https://github.com/f4exb/sdrangel) | Produce correct service lists and continuous audio from permitted regional samples |
| Additional satellite imagery | Per-instrument demodulation, frame sync, FEC and image assembly. Compare [SatDump](https://github.com/SatDump/SatDump) | Validate a known image and count bad frames |
| DVB-S/S2 and amateur digital television | Adequate RF front end, signal within passband, timing, FEC, transport demux and video decoder | Recover a known open test stream with stable continuity counters |
| Additional weather sensors | Compare decoder versions, port parsers with attribution and validate checksums using owned devices | Positive and negative fixtures for every model |
| Better unknown-signal handling | Add IQ replay into receive decoders, calibrated confidence, gap metadata and a decoder shortlist | Repeat tests on the same clip, include undecidable examples |

For a phone, prioritize reliable capture and reproducible test files before heavy parallel decoding. The always-on desktop can process recorded files later. No desktop service or automatic upload is enabled here.

## Added profiles in 0.7 and navigation in 0.8

Find and Audio → Browse now include Pulse, Grid and Signals alongside the original seven categories. Pulse includes 4-PAM, 8-PSK, OQPSK, GFSK and GMSK. Grid includes 16-APSK and 32 through 256 rectangular QAM profiles. Signals includes ISB, DTMF, CCIR, ZVEI-1 and WWV pulse classification. See the [status matrix](COVERAGE.md) for the limitations of each one.

## Detector benchmark for 0.6

Each row compares 4,096 decisions per condition at 1,200 Bd and 48 kS/s with four offsets into the first symbol. Clean uses rectangular test symbols. Noise uses independent Gaussian components with standard deviation 2 in the generator's IQ units. The last column adds 25 Hz carrier error. Scores allow a one-symbol alignment correction per 32-symbol block after acquisition. Results rounded to one decimal place. This checks detector decisions only. No RF front end, live channel filtering, fading, multipath, pulse shaping, sample loss or packet validation is included. Source in [Bench.java](Bench.java).

| Mode | Clean | Noise | Noise + 25 Hz |
|---|---:|---:|---:|
| BPSK | 100.0% | 100.0% | 100.0% |
| QPSK | 100.0% | 100.0% | 100.0% |
| DBPSK | 100.0% | 100.0% | 100.0% |
| DQPSK | 100.0% | 100.0% | 100.0% |
| D8PSK | 100.0% | 100.0% | 100.0% |
| OOK | 100.0% | 100.0% | 100.0% |
| FSK2 | 100.0% | 100.0% | 100.0% |
| FSK4 | 100.0% | 100.0% | 100.0% |
| FSK8 | 100.0% | 100.0% | 100.0% |
| MSK | 100.0% | 100.0% | 100.0% |
| ASK4 | 100.0% | 100.0% | 100.0% |
| ASK8 | 99.9% | 99.8% | 99.7% |
| PI4 | 100.0% | 100.0% | 100.0% |
| D16 | 100.0% | 100.0% | 100.0% |
| QAM16 | 100.0% | 100.0% | 100.0% |
