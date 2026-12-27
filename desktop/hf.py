"""Local-only amateur C8 receiver. Python 3.10+, numpy, scipy, optional WSJT-X."""
from datetime import datetime, timezone
from pathlib import Path
from math import ceil, gcd
import argparse, shutil, subprocess, tempfile, wave
import numpy as np
from scipy.signal import resample_poly

# Defaults for a complete UTC-aligned receive slot, in seconds.
slots={'ft4':7.5,'ft8':15,'jt9':60,'jt65':60,'q65':60,'msk144':15,'wspr':120}

def metadata(path):
    info=dict(line.split('=',1) for line in path.with_suffix('.txt').read_text().splitlines() if '=' in line)
    if not info.get('format','').startswith('c8'): raise ValueError('Expected signed C8')
    rate=int(info['sample_rate'])
    if not 24000<=rate<=20000000: raise ValueError('Unsupported sample rate')
    if path.stat().st_size%2: raise ValueError('Incomplete IQ pair')
    return rate,int(info['center_frequency'])

def extract(path,dial,start,length):
    """Upper sideband 0–4.5 kHz. Stream guarded blocks so RAM usage stays bounded."""
    fs,center=metadata(path)
    if abs(dial+2250-center)+2250>=fs/2: raise ValueError('Dial outside sampled passband')
    offset=round(start*fs)
    count=round(length*fs)
    if offset<0 or offset+count>path.stat().st_size//2: raise ValueError('Need a full slot inside the file')
    if not 0<length<=120: raise ValueError('Use up to 120 s at a time')
    common=gcd(fs,12000)
    up,down=12000//common,fs//common
    if down>10000: raise ValueError('Choose a standard sample rate')
    step=down*max(1,524288//down)
    padding=32*down
    iq=np.memmap(path,mode='r',dtype=np.int8).reshape(-1,2)
    out=[]
    for i in range(0,count,step):
        end=min(count,i+step)
        first=max(0,i-padding)
        last=min(count,end+padding)
        z=iq[offset+first:offset+last]
        x=z[:,0].astype(np.float32)+1j*z[:,1].astype(np.float32)
        # Shift wanted sideband to baseband and filter before forming real audio.
        x*=np.exp((-2j*np.pi*(dial+2250-center)/fs)*np.arange(first,last))
        y=resample_poly(x,up,down)
        a=(i-first)*up//down
        out.append(y[a:a+ceil((end-i)*up/down)])
    y=np.concatenate(out)[:round(length*12000)]
    n=np.arange(len(y))
    # Suppress negative frequencies before taking the real part.
    bins=np.fft.fftfreq(len(y),1/12000)+2250
    z=np.fft.ifft(np.fft.fft(y)*((bins>=50)&(bins<=4500)))
    audio=(z*np.exp(2j*np.pi*(2250/12000)*n)).real
    return np.round(audio*28000/max(1,np.max(abs(audio)))).astype('<i2')

def save(audio,path):
    with wave.open(str(path),'wb') as f:
        f.setparams((1,2,12000,0,'NONE','NONE'))
        f.writeframes(audio.tobytes())

def decode(path,mode,dial):
    program='wsprd' if mode=='wspr' else 'jt9'
    exe=shutil.which(program)
    if not exe: raise RuntimeError('Install WSJT-X and put '+program+' on PATH')
    with tempfile.TemporaryDirectory() as work:
        inp=Path(work)/path.name
        shutil.copyfile(path,inp)
        if mode=='wspr': args=['-f',str(dial/1e6)]
        else:
            helptext=subprocess.run([exe,'--help'],cwd=work,stdout=subprocess.PIPE,stderr=subprocess.STDOUT,text=True,timeout=15).stdout
            if '--'+mode not in helptext: raise RuntimeError('Installed jt9 lacks --'+mode)
            args=['--'+mode,'-p',str(slots[mode])]
        result=subprocess.run([exe,*args,inp.name],cwd=work,timeout=240,text=True,stdout=subprocess.PIPE,stderr=subprocess.STDOUT)
        if result.returncode: raise RuntimeError(result.stdout[-1000:])
        return result.stdout

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('capture',type=Path)
    p.add_argument('--dial',type=int,required=True,help='USB dial in Hz')
    p.add_argument('--skip',type=float,default=0,help='Seconds to skip to reach aligned slot')
    p.add_argument('--mode',choices=[*slots,'wav'],required=True)
    p.add_argument('--seconds',type=float,default=30,help='WAV only')
    p.add_argument('--utc',required=True,help='UTC at first selected sample, YYYY-MM-DDTHH:MM:SS.sss')
    p.add_argument('--out',type=Path,required=True,help='New output directory')
    a=p.parse_args()
    t=datetime.fromisoformat(a.utc)
    if t.tzinfo is None:t=t.replace(tzinfo=timezone.utc)
    t=t.astimezone(timezone.utc)
    if a.mode!='wav' and abs(t.timestamp()/slots[a.mode]-round(t.timestamp()/slots[a.mode]))*slots[a.mode]>.01:
        p.error('Select an aligned UTC slot')
    audio=extract(a.capture,a.dial,a.skip,slots.get(a.mode,a.seconds))
    a.out.mkdir(parents=True,exist_ok=False)
    wav=a.out/t.strftime('%y%m%d_%H%M.wav' if a.mode in ('wspr','jt9','jt65','q65') else '%y%m%d_%H%M%S.wav')
    save(audio,wav)
    if a.mode!='wav':
        result=decode(wav,a.mode,a.dial)
        (a.out/'result.txt').write_text(result)
        print(result)
if __name__=='__main__':main()
