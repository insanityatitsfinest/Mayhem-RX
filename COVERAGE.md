# Protocol coverage and limits

Android 0.8 • Unofficial Mayhem RX extension • [Receiver field guide](RECEIVER-GUIDE.md) • [Local HF helper](desktop/README.md)

Read this as an implementation inventory. The unit of testing is a feature, not a passing name match. The QA build uses the [pinned upstream Android tree](https://github.com/RocketGod-git/mayhem-mobile/tree/62962dcb16894976fddf66e43e3dd9d6513c1195/app/src/main/java/com/rocketgod/mayhem). The upstream source references below are implementation evidence, not proof that a station can be received or that a protocol is supported in full. “Open” means that a dedicated working path was not verified in this build. Some may have partial data or shared primitives in the code.

## Audio and analysis

| Request | Status and entry point |
|---|---|
| Synchronous AM, DSB, ISB, FM stereo | Audio → Browse → SAM, SAU, SAL, DSB, ISB and MPX. ISB separates the two channels into left and right. MPX uses the FM pilot. Stereo output targets USB, with mono on drift-corrected network input |
| ASK/OOK, PAM | ASK listening, OOK decisions, 4-ASK, 8-ASK and signed 4-PAM |
| 2/4/8-FSK, GFSK, MSK/GMSK | Centered discriminator decisions. GFSK and GMSK are experimental smoothed monitors. Fixed spacing and baud assumptions apply |
| BPSK through 8PSK, OQPSK, π/4-DQPSK | Absolute 2/4/8-PSK, offset QPSK, differential 2/4/8/16-PSK and PI4. PSK8 expects phase alignment. OQPSK assumes Q lags I |
| APSK, QAM | 16-APSK with a single 4+12 geometry. 16-QAM with experimental carrier recovery. Rectangular 32, 64, 128, 256-QAM need aligned axes. Grid indices are not Gray-decoded messages |
| OFDM, spread spectrum, LoRa chirps | Existing standard-specific blocks in HD Radio, Cell, WLAN and Mesh. No arbitrary OFDM, code search or universal spread-spectrum receiver. Mesh handles selected LoRa profiles |
| Unknown-signal auto-identification and protocol guesses | Search and Analyzer use signal features and known formats. Guesses require independent verification |
| Symbol rate, constellation, eye | Live Eye estimates rate on suitable ASK/OOK/FSK, supports manual rates and plots an eye plus the I×Q cloud. It does not solve arbitrary carrier/timing recovery |
| Bit and packet viewer, CRC, error correction | Analyzer shows bursts and frame fields, and tests checksums. Known protocols have their own FEC. No general unknown-FEC finder |

## Protocol matrix

| Family | Existing or added | Open or limited |
|---|---|---|
| Voice | Repeaters includes D-STAR, System Fusion and M17. Dispatch includes dPMR, EDACS, LTR and MPT 1327 recognition and system handling | FreeDV open. EDACS ProVoice indication does not decode audio. Signaling support never guarantees a particular voice codec |
| Signaling and alerts | CTCSS, DCS, DTMF, two-tone, MDC1200 and FleetSync in the existing receiver family. New FM DTMF and CCIR/ZVEI-1 five-tone labels. SAME in the existing NFM weather path | Golay paging and ERMES open. A Golay error-correcting code inside a different format is not a pager decoder |
| Aviation and drones | HFDL in Flight Messages. Existing ADS-B and UAT are separate formats | Mode A/C, CPDLC, ADS-C, VOR, ILS, FLARM, drone Remote ID and 406 MHz distress-message decoding unverified. Do not use this app for navigation or safety alerts |
| Marine and rail | Marine DSC recognition in the analog identity engine, AIS in Ships, weather fax via FAX, head-of-train in Trains | NAVTEX, VDES and ATCS open. VHF DSC support does not imply every MF/HF variant |
| Ham and HF | Existing 2G ALE and satellite 9600 G3RUH packet. New Feld Hell, Morse text, ITA2 and ASCII. WWV shows 100 Hz short/long/marker pulse decisions | WWV UTC assembly and CHU open. No verified Olivia, Contestia, generic MFSK text, THOR, DominoEX, SITOR, PACTOR I, STANAG 4285, FX.25 or IL2P path |
| Weak-signal amateur | FT8 in upstream Ham. **Desktop only** FT4, WSPR, JT65, JT9, Q65 and FT8 WAV adapter | MSK144 conditional on installed jt9 support, unavailable in tested Ubuntu package. No new native phone decoder for these desktop modes |
| Space | Existing ORBCOMM satellite reports and selected packet telemetry from CubeSats. APT and LRPT paths are distinct from HRPT | GOES HRIT, HRPT, MetOp, Elektro-L, Iridium ring alerts and Argos open. No universal spacecraft payload interpretation |
| GNSS and radio astronomy | Spectrum and recording are available | GPS, Galileo, GLONASS and BeiDou SDR navigation solutions open. Phone GPS metadata is unrelated. Hydrogen-line observation needs a calibrated, integrated spectrum with suitable antenna, filtering and low-noise gain. It is a spectral measurement, not a packet protocol |
| Broadcast | RDS, stereo pilot and stereo difference subcarrier, HD Radio and ATSC functions | Other FM subcarriers, DAB+, broadcast DRM, DVB-T/T2, DVB-S/S2, ISDB-T, analog TV and FPV video open. Many television channels require a specific RF front end or bandwidth |
| Smart devices | Devices has Z-Wave, selected EnOcean ERP1 and Insteon parsers. KNX-RF fields are present in the M-Bus family | ANT+ entry marked disabled in the upstream registry. Thread, Sigfox, Wi-SUN, nRF24, Bluetooth LE Coded long range and DECT presence open. Generic BLE or 802.15.4 reception is insufficient |
| Cell tower information | Cell uses public broadcast system information. GSM and UMTS neighboring-carrier descriptions can come from LTE SIB7 and SIB6 | Direct standalone GSM, UMTS and NB-IoT tower decoders open. No subscriber collection added |

## Source checks

All paths below refer to the pinned Android tree above. Source inventory CI is a keyword search. A match alone is not counted as working support.

- Radio modes and packet tools — core/Apps.kt, core/Classifier.kt, core/liveeye/LiveEye.kt, core/analyzer/Demod.kt, ui/AnalyzerScreen.kt and ui/LiveEyeScreen.kt.
- Voice and signaling — core/hamid/Channel.kt, core/hamid/Analog.kt, core/fleet/Fleet.kt, core/Dispatch.kt and ui/SettingsScreen.kt.
- Telemetry — core/sat/Sats.kt, core/sat/SatDecoders.kt, core/trains/TrainsDsp.kt and core/cell/Feed.kt.
- Device registry — core/r433/Registry.kt, core/r433/R433Processor.kt and devices/Oddments.kt, HomeAuto2.kt, MBus.kt and Telemetry.kt in that package.
- Added receiver code — [ExtraRx.java](ExtraRx.java), [Check.java](Check.java), [Bench.java](Bench.java) and [Android integration patch](audio.patch).

## Limits on use

The app cannot guarantee coverage of every signal in a frequency range. Capture only your own signals or signals you have permission to record. A saved waveform is not plaintext. No new operation bypasses encryption. Nothing uploads the user's IQ files in the added receiver or desktop helper. Android USB permissions and thermal reporting work without rooting the phone.
