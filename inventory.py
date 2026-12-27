"""List Android source mentions for review. A keyword hit never proves a decoder."""
import re,sys,pathlib
base=pathlib.Path(sys.argv[1])/'app/src/main/java/com/rocketgod/mayhem'
terms="""D-STAR|Fusion|C4FM|M17|dPMR|FreeDV|EDACS|LTR|MPT1327|CTCSS|DCS|DTMF|two tone|five tone|MDC1200|FleetSync|SAME|Golay|ERMES|HFDL|Mode A|Mode C|CPDLC|ADS-C|VOR|ILS|FLARM|Remote ID|406 MHz|Cospas|NAVTEX|DSC|WEFAX|VDES|ATCS|head of train|FT4|WSPR|JT65|JT9|Q65|MSK144|Olivia|Contestia|MFSK|THOR|DominoEX|Hellschreiber|SITOR|PACTOR|ALE|STANAG|9600|FX.25|IL2P|WWV|CHU|HRIT|HRPT|MetOp|Elektro|Orbcomm|Iridium|Argos|CubeSat|GPS|Galileo|GLONASS|BeiDou|hydrogen|RDS|SCA|DAB|DRM|DVB|ISDB|NTSC|PAL|FPV|Z-Wave|Thread|Sigfox|Wi-SUN|EnOcean|KNX|Insteon|ANT+|nRF24|LE coded|DECT|GSM|UMTS|NB-IoT|constellation|symbol rate|eye diagram|CRC|Viterbi|LoRa|GFSK|MSK|GMSK|APSK|QAM|OFDM|OQPSK|DSSS|ISB|PAM""".split('|')
def key(s):return re.sub('[^a-z0-9]','',s.lower())
keys={key(t):t for t in terms}
rx=re.compile(r'(?<![A-Za-z])(?:'+'|'.join('[- _.]?'.join(map(re.escape,key(t))) for t in terms)+r')(?![a-z])',re.I)
files={t:set() for t in terms}
for path in base.rglob('*.kt'):
    s=path.read_text(errors='replace')
    for match in rx.finditer(s):
        files[keys[key(match.group())]].add(str(path.relative_to(base)))
for k,v in files.items():
    print('AUDIT',k,len(v),','.join(sorted(v)[:5]))
