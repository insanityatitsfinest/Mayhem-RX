# Local amateur HF decoder bridge

Use this optional helper on a Linux desktop or WSL2 with your own recordings. It is separate from the Android APK. It does not connect to a radio, send anything, upload samples, or change the phone. Python reads the signed interleaved .c8 file and the matching .txt metadata written by Capture. A complex mixer and a polyphase resampler select USB audio between 50 and 4,500 Hz. The result is mono, 16-bit, 12 kHz WAV. For a decoder mode, the local WSJT-X tools process a single time slot.

## Install on Ubuntu

```sh
sudo apt-get update
sudo apt-get install --no-install-recommends python3-scipy wsjtx
/usr/bin/python3 desktop/test_hf.py
```

Keep the .c8 and .txt next to each other. Use the USB dial in hertz. The example uses a recording whose passband includes the selected dial and the audio above it. The first FT4 slot begins 2.5 seconds into this example file at exactly noon UTC. Supply the real offset and UTC for your file.

```sh
/usr/bin/python3 desktop/hf.py radio.c8 --dial 14080000 --skip 2.5 --utc 2026-12-26T12:00:00 --mode ft4 --out ft4-check
```

Mode | Seconds required | Decoder
---|---:|---
ft4 | 7.5 | jt9 --ft4
ft8 | 15 | jt9 --ft8
jt9 | 60 | jt9 --jt9
jt65 | 60 | jt9 --jt65
q65 | 60 | jt9 --q65 (default submode)
msk144 | 15 | Requires a jt9 build offering --msk144
wspr | 120 | wsprd, two-minute mode
wav | 1–120 | WAV only, use --seconds

The app names files using local time to the second. That is insufficient to infer an exact UTC slot boundary, especially for FT4. Use a known start time, account for dropped buffers and choose the first complete slot. No automatic timing search or frequency calibration is performed. Choose a new output directory on each run. If the tool is absent the WAV remains available. A zero-message result is normal on silence and proves no RF performance.

Ubuntu CI also recovered reference messages from simulated C8 for all six listed working modes. It checked tone extraction, rejection of an opposite-sideband tone, truncation handling and decoder startup on silence. The tested package ran FT4, FT8, JT9, JT65, Q65 and WSPR. It lacks the MSK144 flag. Compare with the [WSJT-X manual](https://wsjt.sourceforge.io/wsjtx-main_en.html) and [jt9 options](https://github.com/WSJTX/wsjtx/blob/master/lib/jt9.f90).
