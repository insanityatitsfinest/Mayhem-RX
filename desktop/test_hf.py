from hf import *
def test():
    with tempfile.TemporaryDirectory() as td:
        p=Path(td)/'radio.c8'
        fs=1920000
        p.with_suffix('.txt').write_text('sample_rate=1920000\ncenter_frequency=14000000\nformat=c8 (signed int8 I,Q)\n')
        n=np.arange(fs)
        z=sum(30*np.exp((2j*np.pi*f/fs)*n) for f in (11500,9100,23500))
        np.stack([z.real,z.imag],axis=1).round().astype('i1').tofile(p)
        a=extract(p,14010000,0,1)
        assert len(a)==12000
        s=abs(np.fft.rfft(a))
        assert np.argmax(s)==1500 and s[1500]>100*s[900]
        try:extract(p,14010000,.1,1)
        except ValueError:pass
        else:raise AssertionError('Truncated slot accepted')
        print('USB tone, image rejection and file length OK')
        for mode,seconds in slots.items():
            w=Path(td)/('261226_1200.wav' if mode=='wspr' else '261226_120000.wav')
            save(np.zeros(round(seconds*12000),dtype='<i2'),w)
            try: print(mode,decode(w,mode,14010000)[-120:])
            except RuntimeError as e:print(mode,'Unavailable:',str(e)[:160])
if __name__=='__main__':test()
