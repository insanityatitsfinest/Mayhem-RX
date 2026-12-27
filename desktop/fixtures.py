"""Offline public WSJT-X simulator inputs, passed through synthetic IQ8 and the adapter."""
from hf import *
from scipy.signal import hilbert

examples={
    'wspr':['wsprsim','-o','261226_1200.c2','-s','-5','K1ABC FN42 33'],
    'ft4':['ft4sim_mult','1','1'],
    'ft8':['ft8sim','K1ABC W9XYZ EN37','1500','0','0','1','1','-5'],
    'jt9':['jt49sim','K1ABC W9XYZ EN37','9A','1','0','0','0','1','-5'],
    'jt65':['jt65sim','-n','1','-s','0'],
    'q65':['q65sim','K1ABC W9XYZ EN37','A','1500','0','0','0','1','60','1','1','-5'],
}
def generate(mode,command):
    with tempfile.TemporaryDirectory() as td:
        base=Path(td)
        if mode=='ft4':
            (base/'messages.txt').write_text('File 1\n'+' '*34+' -5  0.0  900 K1ABC W9XYZ EN37\n')
        r=subprocess.run(command,cwd=base,timeout=60,stdout=subprocess.PIPE,stderr=subprocess.STDOUT)
        if mode=='wspr':
            iq=np.fromfile(base/'261226_1200.c2',dtype='<c8',offset=26).conj()
            y=resample_poly(iq,32,1)
            audio=(y*np.exp(2j*np.pi*1500*np.arange(len(y))/12000)).real
            save((audio*20000/max(abs(audio))).astype('<i2'),base/'wspr.wav')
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
        wav=base/('261226_1200.wav' if mode in ('wspr','jt9','jt65','q65') else '261226_120000.wav')
        save(extract(path,14000000,0,slots[mode]),wav)
        result=decode(wav,mode,14000000)
        print('FIXTURE',mode,repr(result[:480]))
        return 'K1ABC' in result
if __name__=='__main__':
    passed=[]
    for mode,cmd in examples.items():
        try:
            if generate(mode,cmd):passed.append(mode)
        except Exception as e: print('FIXTURE',mode,'unavailable',repr(e))
    print('Signals decoded:',passed)
    if set(passed)!=set(examples):raise SystemExit('Missing reference messages')
