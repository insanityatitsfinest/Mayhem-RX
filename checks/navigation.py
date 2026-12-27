"""Exercise the installed QA build using only emulator UI Automator and adb."""
import re,subprocess,time,xml.etree.ElementTree as ET
from pathlib import Path
def adb(*args):
    return subprocess.check_output(['adb',*map(str,args)],timeout=40)
def screen(name):
    Path('evidence').mkdir(exist_ok=True)
    Path('evidence/'+name+'.png').write_bytes(adb('exec-out','screencap','-p'))
def find(label,click=True,attribute='text'):
    last=[]
    for _ in range(4):
        time.sleep(1)
        try:
            adb('shell','uiautomator','dump','/sdcard/window.xml')
            nodes=list(ET.fromstring(adb('exec-out','cat','/sdcard/window.xml')).iter('node'))
        except (subprocess.SubprocessError,ET.ParseError):continue
        last=[x.get('text') for x in nodes if x.get('text')]
        if "UPDATE AVAILABLE" in last and "SKIP" in last and label != "SKIP":
            find("SKIP")
            continue
        for node in nodes:
            if label.casefold() not in [s.strip().casefold() for s in node.get(attribute,'').split('\n')]:continue
            a,b,c,d=map(int,re.findall(r'\d+',node.get('bounds')))
            if click:adb('shell','input','tap',(a+c)//2,(b+d)//2)
            print('PASS',label,flush=True)
            return
    screen('problem')
    print(last[-55:])
    raise AssertionError(label)
app='com.rocketgod.mayhem.rx'
adb('shell','wm','size','432x960')
adb('shell','wm','density','160')
adb('install','-g','-r','Mayhem-RX-0.13.apk')
def launch():
    adb('shell','am','start','-W','-n',app+'/com.rocketgod.mayhem.MainActivity')
    time.sleep(5)
launch()
screen('start')
find('Find')
find('Search tools and protocols',attribute='content-desc')
adb('shell','input','text','morse')
find('Morse to text',False)
if b'mInputShown=true' in adb('shell','dumpsys','input_method'):adb('shell','input','keyevent','4')
time.sleep(1)
screen('search')
find('Pin Morse to text',attribute='content-desc')
find('Morse to text')
find('Browse  ›',False)
screen('receiver')
find('Browse  ›')
find('Pinned')
find('Morse to text',False)
screen('pinned')
find('Close')
find('Find')
find('Recent')
find('Morse to text',False)
adb('shell','am','force-stop',app)
launch()
find('Find')
find('Pinned')
find('Morse to text',False)
find('Unpin Morse to text',attribute='content-desc')
print('Finder, mode switch, recent list and saved pins passed')
find('Close')
find('Find')
find('Search tools and protocols',attribute='content-desc')
adb('shell','input','text','page')
find('Pagers',False)
if b'mInputShown=true' in adb('shell','dumpsys','input_method'):adb('shell','input','keyevent','4')
find('Pagers')
find('TEXT',False)
screen('pager')
find('ALL 0')
find('TEXT')
print('Pager opened and feed filters switched')
find('DECODE')
find('Encoded input')
adb('shell','input','text','48656C6C6F')
if b'mInputShown=true' in adb('shell','dumpsys','input_method'):adb('shell','input','keyevent','4')
find('Convert')
find('Hello',False)
screen('conversion')
find('Close')
print('Offline hex conversion passed')
find('DECODE')
find('Encoded input')
weather = "~&=+&OB\\Y]Y]Y]Z]YP&'&'XYZ [88]"
adb('shell','input','text',weather.encode().hex())
if b'mInputShown=true' in adb('shell','dumpsys','input_method'):adb('shell','input','keyevent','4')
find('Convert')
find('Ambient weather · XYZ · 43°F',False)
screen('decoded-weather')
print('Weather page passed')
