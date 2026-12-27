"""Offline public WSJT-X simulator inputs, passed through synthetic IQ8 and the adapter."""
from hf import *
from scipy.signal import hilbert

examples={
    'ft4':['ft4sim_mult','2','1'],
    'ft8':['ft8sim','K1ABC W9XYZ EN37','1500','0','0','1','1','-5'],
    'jt9':['jt49sim','K1ABC W9XYZ EN37','9A','1','0','0','0','1','-5'],
    'jt65':['jt65sim','-n','1','-s','-5'],
    'q65':['q65sim','K1ABC W9XYZ EN37','A','1500','0','0','0','1','60','1','1','-5'],
}
def generate(mode,command):
    with tempfile.TemporaryDirectory() as td:
        base=Path(td)
        r=subprocess.run(command,cwd=base,timeout=60,stdout=subprocess.PIPE,stderr=subprocess.STDOUT)
        files=list(base.glob('*.wav'))
        if not files:raise RuntimeError(r.stdout.decode(errors='replace')[:280])
        with wave.open(str(files[0]),'rb') as w:
            assert w.getframerate()==12000 and w.getnchannels()==1
            x=np.frombuffer(w.readframes(w.getnframes()),dtype='<i2').astype('f')
        count=int(slots[mode]*12000)
        x=np.pad(x[:count],(0,max(0,count-len(x))))
        z=resample_poly(hilbert(x),2,1)
        z*=95/max(1,np.abs(z).max())
        path=base/'test.c8'
        np.stack([z.real,z.imag],axis=1).round().astype('i1').tofile(path)
        path.with_suffix('.txt').write_text('sample_rate=24000\ncenter_frequency=14000000\nformat=c8\n')
        wav=base/'261226_120000.wav'
        save(extract(path,14000000,0,slots[mode]),wav)
        result=decode(wav,mode,14000000)
        print('FIXTURE',mode,repr(result[:480]))
        return 'K1ABC' in result or (mode=='ft4' and len(result.strip().splitlines())>1)
if __name__=='__main__':
    passed=[]
    for mode,cmd in examples.items():
        try:
            if generate(mode,cmd):passed.append(mode)
        except Exception as e: print('FIXTURE',mode,'unavailable',repr(e))
    print('Signals decoded:',passed)
    if not passed:raise SystemExit('No fixture decoded')
