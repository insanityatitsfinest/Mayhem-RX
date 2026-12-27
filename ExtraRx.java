// SPDX-License-Identifier: GPL-3.0-or-later
package com.rocketgod.mayhem.core;

/** One instance per DSP worker. Input is channelized complex baseband. */
public final class ExtraRx {
    public enum Kind {
        CW(220, "CW · Morse tone · 440 Hz channel"),
        CWR(220, "CWR · Reverse pitch direction · 440 Hz channel"),
        SAM(5000, "Synchronous AM · Fine-tune close to the carrier"),
        DSB(3200, "Double sideband · Suppressed carrier · Center carefully"),
        AMN(2600, "Narrow AM · 5.2 kHz channel"),
        PM(5500, "Phase modulation · Center on the carrier"),
        FMN(4000, "Very narrow FM · ±1.25 kHz deviation"),
        AMW(9000, "Wide AM · 18 kHz channel"),
        ASK(6000, "ASK / OOK · Listen to amplitude changes"),
        FSK(6000, "FSK · Listen to frequency shifts"),
        SAU(5200, "Synchronous AM · Upper sideband"),
        SAL(5200, "Synchronous AM · Lower sideband"),
        USN(2200, "Narrow upper sideband · 2.2 kHz"),
        LSN(2200, "Narrow lower sideband · 2.2 kHz"),
        MPX(100000, "Broadcast FM stereo · Automatic mono fallback"),
        BPSK(4000, "BPSK · Raw polarity · May invert"),
        QPSK(4000, "QPSK · Raw quadrants · Rotation ambiguous"),
        DBPSK(4000, "Differential BPSK · Phase changes"),
        DQPSK(4000, "Differential QPSK · Quarter turns"),
        D8PSK(4000, "Differential 8-PSK · Eighth turns"),
        OOK(4000, "On-off keying · Balanced bits"),
        FSK2(5000, "Binary FSK · Center between tones"),
        FSK4(5500, "4-FSK · 1200 Hz spacing"),
        FSK8(5500, "8-FSK · 600 Hz spacing"),
        MSK(4000, "Minimum shift keying · ±baud/4"),
        ASK4(4500,"4-ASK · Even amplitude levels from zero"),
        ASK8(4500,"8-ASK · Even amplitude levels from zero"),
        PI4(4500,"π/4 DQPSK · Raw phase steps"),
        D16(4500,"Differential 16-PSK · Hexadecimal phase steps"),
        QAM16(4500,"16-QAM · Aligned axes · Hexadecimal grid index"),
        PAM4(5000,"4-PAM · Signed levels · Phase aligned"),
        PSK8(5000,"8-PSK · Absolute phase · Aligned axes"),
        OQPSK(5000,"Offset QPSK · Q delayed by half a symbol"),
        GFSK(5500,"Gaussian FSK · Centered discriminator"),
        GMSK(4500,"Gaussian MSK · Centered discriminator"),
        APSK(5000,"16-APSK · 4+12 · Radius ratio 2.85"),
        Q32(5000,"32-QAM · Rectangular 8×4"),
        Q64(5000,"64-QAM · Square 8×8"),
        Q128(5000,"128-QAM · Rectangular 16×8"),
        Q256(5000,"256-QAM · Square 16×16"),
        MORSE(250,"Morse · Center the carrier · Select WPM"),
        RTTY(320,"ITA2 · 170 Hz shift · Center between tones"),
        ASCII(450,"ASCII · 7 data bits · No parity · 1 stop"),
        FAX(1400,"Radiofax · Tune assigned RF center · Lines/min"),
        HELL(500,"Feld Hell · 122.5 pixels/s · Tune carrier"),
        ISB(4000,"Independent sidebands · USB left · LSB right"),
        DTMF(6500,"FM · DTMF digits"),
        CCIR(6500,"FM · CCIR five-tone symbols"),
        ZVEI(6500,"FM · ZVEI-1 five-tone symbols"),
        WWV(2000,"AM · WWV 100 Hz pulses · 0, 1, marker P");
        public boolean monitor(){return ordinal()>=ISB.ordinal();}
        public boolean extended(){ return ordinal()>=PAM4.ordinal() && ordinal()<=Q256.ordinal(); }
        public int width(){return this==Q32||this==Q64?8:16;}
        public int levels(){return switch(this){
            case PAM4,OQPSK->4;case PSK8->8;case APSK->16;case Q32->32;
            case Q64->64;case Q128->128;case Q256->256;default->2;
        };}
        public boolean reader(){return ordinal()>=MORSE.ordinal() && !monitor();}
        public int defaultSpeed(){return switch(this){case MORSE->20;case ASCII->110;case RTTY->45;case FAX->120;default->122;};}
        public boolean digital(){return ordinal()>=BPSK.ordinal() && !reader() && !monitor();}
        public final int cutHz;
        public final String description;
        Kind(int cutHz, String description) {
            this.cutHz = cutHz;
            this.description = description;
        }
    }

    /** Two seconds of synthetic channel samples. Never connects to USB. */
    public static short[] preview(Kind k, int pitch) {
        if(k==Kind.MPX){
            Stereo decoder=new Stereo(240000);
            short[] samples=new short[192000];
            int pos=0;
            for(int n=0;n<480000;n++){
                double t=2*Math.PI*n/240000, pilot=19000*t;
                int sign=n<240000?1:-1;
                double wave=0.25*Math.sin((sign==1?440:660)*t);
                if(decoder.feed(0.09*Math.sin(pilot)+wave*(1+sign*Math.sin(2*pilot)))){
                    samples[pos++]=(short)(decoder.left*.55);
                    samples[pos++]=(short)(decoder.right*.55);
                }
            }
            return samples;
        }
        final int rate = 48000;
        ExtraRx rx = new ExtraRx(k, rate, pitch);
        short[] out = new short[2*rate*(k==Kind.ISB?2:1)];
        boolean keyed = k == Kind.CW || k == Kind.CWR;
        double a = 0, b = 0;
        for (int n=0; n<2*rate; n++) {
            double t = n/(double)rate;
            double f = t < 1 ? 440 : 660;
            double signal = Math.sin(2*Math.PI*f*t);
            double target = keyed ? ((n/6000)%3==2 ? 0 : 24) : k==Kind.DSB ? 22*signal : 24+12*signal;
            if (k == Kind.ASK) target = signal > 0 ? 24 : 0;
            if (k == Kind.PM || k == Kind.FMN || k == Kind.FSK) target = 24;
            a += (keyed ? 0.01 : 1)*(target-a);
            b += 2*Math.PI*(keyed ? 80 : 15)/rate;
            if (k == Kind.FMN) b += 2*Math.PI*1250*signal/rate;
            if (k == Kind.FSK) b += 2*Math.PI*(signal > 0 ? 1500 : -1500)/rate;
            double theta = b + (k == Kind.PM ? 0.7*signal : 0);
            if(k==Kind.USN||k==Kind.LSN){theta=(k==Kind.USN?1:-1)*2*Math.PI*f*t; a=24;}
            if(k.extended()){
                int j=n/40,code=(j*71+j/7)%k.levels();
                double re=0,im=0;
                switch(k){
                    case PAM4 -> re=8*(code*2-3);
                    case PSK8 -> {re=24*Math.cos(code*Math.PI/4);im=24*Math.sin(code*Math.PI/4);}
                    case OQPSK -> {re=(code>=2?-16:16);im=(((n+20)/40)%2==0?-16:16);}
                    case APSK -> {double r=code<4?8:22.8,ph=code<4?code*Math.PI/2:(code-4)*Math.PI/6;re=r*Math.cos(ph);im=r*Math.sin(ph);}
                    case GFSK,GMSK -> {
                        b+=2*Math.PI*((code==1?1:-1)*(k==Kind.GMSK?300:1200)-15)/rate;
                        re=24*Math.cos(b);im=24*Math.sin(b);
                    }
                    default -> {int w=k.width();re=(2*(code%w)+1-w)*2;im=(2*(code/w)+1-k.levels()/w)*2;}
                }
                a=Math.hypot(re,im);theta=Math.atan2(im,re);
            } else if(k.digital()){
                int sym=n/40;
                int z=(sym*13+(sym/3)*7)%8;
                a=24;
                switch(k){
                    case BPSK -> theta=Math.PI*(z%2);
                    case QPSK -> theta=Math.PI/4+Math.PI/2*(z%4);
                    case ASK4,ASK8 -> a=4*(z%(k==Kind.ASK4?4:8));
                    case QAM16 -> {
                        double re=6*((sym%4)*2-3), im=6*((sym/4%4)*2-3);
                        theta=Math.atan2(im,re);a=Math.hypot(re,im);
                    }
                    case PI4,D16 -> {
                        if(n%40==0)b+=k==Kind.PI4?Math.PI/4+Math.PI/2*z:Math.PI/8*z;
                        theta=b;
                    }
                    case DBPSK,DQPSK,D8PSK -> {
                        if(n%40==0)b+=2*Math.PI*z/(k==Kind.DBPSK?2:k==Kind.DQPSK?4:8);
                        theta=b;
                    }
                    case OOK -> { if(z%2==0)a=0; }
                    default -> {
                        double shift=switch(k){case FSK4->1200*((z%4)-1.5);case FSK8->600*(z-3.5);case MSK->300*(2*(z%2)-1);default->1200*(2*(z%2)-1);};
                        b+=2*Math.PI*(shift-15)/rate;theta=b;
                    }
                }
            }
            if(k.reader()){
                a=24;
                if(k==Kind.MORSE || k==Kind.HELL){
                    a="1010100011101110111000101010000000".charAt(n/2880)=='1'?24:0;
                    theta=0;
                } else {
                    int bits=k==Kind.RTTY?5:7;
                    int tick=(int)(t*(k==Kind.RTTY?45.45:k.defaultSpeed()));
                    int slot=tick%(bits+3);
                    int word=k==Kind.RTTY?new int[]{20,1,18,18,24}[(tick/(bits+3))%5]:"HELLO".charAt(tick/(bits+3)%5);
                    boolean hi=slot==0||slot==bits+2||slot>=2&&((word>>(slot-2))&1)!=0;
                    b+=2*Math.PI*((k==Kind.FAX?400*Math.sin(2*Math.PI*12*t):hi?85:-85)-15)/rate;
                    theta=b;
                }
            }
            if(k.monitor()){
                double time=2*Math.PI*t;
                int digit=n/9600%5;
                if(k==Kind.WWV){a=24+(t%1<(t<1?.2:.5)?5*Math.sin(time*100):0);}
                else if(k==Kind.ISB){a=22;theta=(t<1?440:-660)*time;}
                else{
                    double tone=k==Kind.DTMF?.5*(Math.sin(time*697)+Math.sin(time*1209)):
                        Math.sin(time*(k==Kind.CCIR?ToneBank.CC:ToneBank.ZV)[digit]);
                    b+=2*Math.PI*((n%9600<7200?1800*tone:0)-15)/rate;
                    theta=b;a=24;
                }
            }
            double v = rx.next((float)(a*Math.cos(theta)), (float)(a*Math.sin(theta)));
            double fade = Math.min(1, Math.min(n, 2*rate-1-n)/1200.0);
            if(k==Kind.ISB){out[2*n]=(short)(fade*rx.upper*.6);out[2*n+1]=(short)(fade*rx.lower*.6);continue;}
            out[n] = (short)(fade*Math.max(-5000, Math.min(5000, v))*0.55);
        }
        return out;
    }
    /** Pilot-referenced FM multiplex decoder with matched L+R / L-R filters. */
    public static final class Stereo {
        final double rad, rate, lp, de;
        final Low sum, diff;
        double phase, ip, qp, blend, l, r, time;
        public float left, right;
        public Stereo(double rate) {
            this.rate=rate;
            rad=2*Math.PI*19000/rate;
            lp=1-Math.exp(-2*Math.PI*25/rate);
            de=1-Math.exp(-1/(rate*75e-6));
            sum=new Low(rate); diff=new Low(rate);
        }
        public boolean feed(double x) {
            double s=Math.sin(phase), c=Math.cos(phase);
            ip+=lp*(x*s-ip);
            qp+=lp*(x*c-qp);
            double power=ip*ip+qp*qp;
            blend+=lp*0.1*((power>0.00035?1:0)-blend);
            // sin(2*(phase+pilotOffset)) from the pilot's complex phasor.
            double sub=(2*s*c*(ip*ip-qp*qp)+(c*c-s*s)*2*ip*qp)/Math.max(1e-9,power);
            phase+=rad;
            if(phase>=2*Math.PI) phase-=2*Math.PI;
            double a=sum.next(x), b=diff.next(2*x*sub)*blend;
            l+=de*(a+b-l); r+=de*(a-b-r);
            time+=48000;
            if(time<rate)return false;
            time-=rate;
            left=(float)(l*9000); right=(float)(r*9000);
            return true;
        }
        static final class Low {
            final double[] b=new double[4], a1=new double[4], a2=new double[4], u=new double[4], v=new double[4];
            Low(double fs) {
                double w=2*Math.PI*13500/fs;
                for(int k=0;k<4;k++){
                    double t=Math.sin(w)*Math.cos(Math.PI*(2*k+1)/16);
                    b[k]=(1-Math.cos(w))/(2*(1+t));
                    a1[k]=-2*Math.cos(w)/(1+t);
                    a2[k]=(1-t)/(1+t);
                }
            }
            double next(double x){
                for(int k=0;k<4;k++){
                    double z=b[k]*x, y=z+u[k];
                    u[k]=2*z-a1[k]*y+v[k]; v[k]=z-a2[k]*y; x=y;
                }
                return x;
            }
        }
    }

    /** Hilbert transformer and matched delay for sideband selection. */
    static final class Side {
        final double[] taps=new double[96], q=new double[384], i=new double[384];
        int pos;
        Side(){
            for(int j=0;j<taps.length;j++){
                int n=2*j+1;
                taps[j]=(1+Math.cos(Math.PI*n/192))/(Math.PI*n);
            }
        }
        double next(double re,double im,boolean upper){
            i[pos]=re; q[pos]=im;
            int mid=(pos+192)%384;
            double h=0;
            for(int j=0;j<96;j++){
                int n=2*j+1;
                h+=taps[j]*(q[(mid+384-n)%384]-q[(mid+n)%384]);
            }
            pos=(pos+1)%384;
            return i[mid]+(upper?-h:h);
        }
    }
    /** Compare eight integrate-and-dump phases and follow the strongest eye. */
    static final class Symbols {
        final Kind k;
        final int rate, baud;
        final double[] si=new double[8],sq=new double[8],score=new double[8];
        int clock,idx,best,count;
        double pi,pq,peak,outer,rotation,velocity,bias;
        // Decision-directed carrier loop for a square 16-QAM grid. The
        // unknown starting quadrant still has to be resolved by framing.
        int grid(double i,double q){
            double c=Math.cos(rotation), s=Math.sin(rotation);
            double a=i*c+q*s, b=q*c-i*s;
            double m=Math.max(Math.abs(a),Math.abs(b));
            if(outer<1e-6 || m>1.9*outer)outer=m;
            if(m>.74*outer)outer+=.1*(m-outer);
            double scale=1.5/Math.max(1e-6,outer);
            int x=slice(1.5+a*scale,3),y=slice(1.5+b*scale,3);
            double error=Math.atan2(b*(x-1.5)-a*(y-1.5),a*(x-1.5)+b*(y-1.5));
            if(count<48)return x+4*y;
            if(trained<64){
                trainI[trained]=i;
                trainQ[trained++]=q;
                if(trained==64){
                    // Coarse offset using the fourth harmonic of the square grid.
                    double bestPower=-1, freq=0, start=0;
                    for(int j=-200;j<=200;j++){
                        double sumI=0,sumQ=0;
                        for(int n=0;n<64;n++){
                            double t=-4*j*.001*n;
                            double re=trainI[n], im=trainQ[n];
                            double f=re*re-im*im, g=2*re*im;
                            double u=g*g-f*f,v=-2*f*g;
                            sumI+=u*Math.cos(t)-v*Math.sin(t);
                            sumQ+=u*Math.sin(t)+v*Math.cos(t);
                        }
                        double power=sumI*sumI+sumQ*sumQ;
                        if(power>bestPower){bestPower=power;freq=j*.001;start=Math.atan2(sumQ,sumI)/4;}
                    }
                    velocity=freq;
                    rotation=start+64*freq+Math.rint((freq*(count-63.5)-start)/(Math.PI/2))*Math.PI/2;
                }
                return x+4*y;
            }
            velocity=Math.max(-.22,Math.min(.22,velocity+.09*error));
            rotation=Math.IEEEremainder(rotation+velocity+.78*error,2*Math.PI);
            return x+4*y;
        }
        static int slice(double x,int max){
            return Math.max(0,Math.min(max,(int)Math.round(x)));
        }
        final StringBuilder recent=new StringBuilder();
        Symbols(Kind k,int rate,int baud){this.k=k;this.rate=rate;this.baud=baud;}
        double audio,axisPeak,disc;
        final double[] delayed=new double[256];
        int delayIndex;
        void offset(double i,double q){
            int lag=Math.min(256,(int)Math.round(.5*rate/baud));
            double old=delayed[delayIndex];
            delayed[delayIndex]=i;delayIndex=(delayIndex+1)%lag;
            put(old,q);
        }
        void shaped(double hz){
            disc+=(1-Math.exp(-2*Math.PI*baud/rate))*(hz-disc);
            put(disc,0);
        }
        int rectangular(double a,double b){
            int w=k.width(),h=k.levels()/w;
            axisPeak=Math.max(axisPeak,Math.max(Math.abs(a),Math.abs(b)*(w-1)/(h-1)));
            double unit=(w-1)/Math.max(1e-6,axisPeak);
            return slice((a*unit+w-1)*.5,w-1)+w*slice((b*unit+h-1)*.5,h-1);
        }
        final double[] trainI=new double[64],trainQ=new double[64];
        int trained;
        void put(double x,double y){
            for(int j=0;j<8;j++){si[j]+=x;sq[j]+=y;}
            clock+=8*baud;
            if(clock<rate)return;
            clock-=rate;
            double a=si[idx]*baud/rate, b=sq[idx]*baud/rate;
            si[idx]=sq[idx]=0;
            score[idx]+=0.06*(a*a+b*b-score[idx]);
            if(idx==best){
                if(k==Kind.ASK4||k==Kind.ASK8){a=Math.hypot(a,b);b=0;}
                double d=Math.atan2(b*pi-a*pq,a*pi+b*pq);
                pi=a;pq=b;
                peak=Math.max(peak*.9995,Math.max(Math.abs(a),Math.abs(b)));
                double norm=Math.max(peak,1e-6);
                if(k==Kind.ASK8||k==Kind.ASK4){
                    if(count<48||outer<.82*peak)outer=peak;
                    if(a>outer*(k==Kind.ASK8?.928:.833))outer+=.08*(a-outer);
                    norm=Math.max(1e-6,outer);
                }
                if(k==Kind.D16){
                    double residual=Math.IEEEremainder(d-bias,Math.PI/8);
                    bias+=.08*residual;
                    d-=bias;
                }
                int code=switch(k){
                    case Q32,Q64,Q128,Q256 -> rectangular(a,b);
                    case PAM4 -> slice(1.5+1.5*a/norm,3);
                    case OQPSK -> (a<0?2:0)+(b<0?1:0);
                    case PSK8 -> (int)Math.round(Math.atan2(b,a)*4/Math.PI)&7;
                    case APSK -> {
                        double r=Math.hypot(a,b), ph=Math.atan2(b,a);
                        axisPeak=Math.max(axisPeak,r);
                        yield r<axisPeak*.68 ? (int)Math.round(ph*2/Math.PI)&3 :
                            4+Math.floorMod((int)Math.round(ph*6/Math.PI),12);
                    }
                    case ASK4 -> slice(3*a/norm,3);
                    case ASK8 -> slice(7*a/norm,7);
                    case QAM16 -> grid(a,b);
                    case PI4 -> (int)Math.round((d-Math.PI/4)*2/Math.PI)&3;
                    case D16 -> (int)Math.round(d*8/Math.PI)&15;
                    case DBPSK -> Math.abs(d)>Math.PI/2?1:0;
                    case DQPSK -> (int)Math.round(d*2/Math.PI)&3;
                    case D8PSK -> (int)Math.round(d*4/Math.PI)&7;
                    case QPSK -> (a<0?2:0)+(b<0?1:0);
                    case FSK4 -> Math.max(0,Math.min(3,(int)Math.round(1.5+a/1200)));
                    case FSK8 -> Math.max(0,Math.min(7,(int)Math.round(3.5+a/600)));
                    default -> a>0?1:0;
                };
                int levels=switch(k){case QAM16,D16 -> 16;case D8PSK,FSK8,ASK8 -> 8;case ASK4,PI4,QPSK,DQPSK,FSK4 -> 4;default -> 2;};
                if(k.extended())levels=k.levels();
                audio=24.0*code/(levels-1)-12;
                if(levels>16)recent.append(Character.forDigit(code>>4,16));
                recent.append(Character.forDigit(code&15,16));
                if(recent.length()>32)recent.delete(0,recent.length()-32);
            }
            idx=(idx+1)%8;
            if(idx==0 && ++count%32==0){
                for(int j=0;j<8;j++)if(score[j]>score[best]*1.03)best=j;
            }
        }
    }
    private Symbols symbols;
    private Side side;
    public String readout(){return tones!=null?tones.text.toString():reader!=null?reader.text.toString():symbols==null?"":symbols.recent.toString();}
    /** Public broadcast / amateur readers. Input is already channel-filtered IQ. */
    static final class Reader {
        final Kind k;
        final int rate, speed;
        final boolean invert;
        final StringBuilder text=new StringBuilder(), marks=new StringBuilder();
        final int[] image;
        int line, pixel;
        double clock,accum,prevI,prevQ,freq,peak,env,phase;
        int samples,run;
        boolean on,figures,mark;
        int bit=-1,word;
        double until;
        static final String[] MORSE={".-","-...","-.-.","-..",".","..-.","--.","....","..",".---","-.-",".-..","--","-.","---",".--.","--.-",".-.","...","-","..-","...-",".--","-..-","-.--","--..","-----",".----","..---","...--","....-",".....","-....","--...","---..","----."};
        static final String LETTERS=" ABCDEFGHIJKLMNOPQRSTUVWXYZ";
        static final String LTR=" E\nA SIU\rDRJNFCKTZLWHYPQOBG MXV ";
        static final String FIG=" 3\n- '87\r$4 ,!:(5\")2#6019?& ./; ";
        Reader(Kind k,int rate,int speed,boolean invert){
            this.k=k;this.rate=rate;this.speed=speed;this.invert=invert;
            image=k==Kind.FAX?new int[512*240]:k==Kind.HELL?new int[240*28]:null;
            if(image!=null)java.util.Arrays.fill(image,0xff202020);
        }
        void write(char c){
            if(c=='\r'||c=='\n')c=' ';
            if(c==' '&&(text.length()==0||text.charAt(text.length()-1)==' '))return;
            text.append(c);
            if(text.length()>96)text.deleteCharAt(0);
        }
        void cw(boolean high){
            double unit=rate*1.2/speed;
            if(high!=on){
                if(on && run>0.3*unit){
                    if(marks.length()<7)marks.append(run<2*unit?'.':'-');
                }
                on=high;run=0;
            }
            run++;
            if(!on && run>=2*unit && marks.length()>0){
                int j=java.util.Arrays.asList(MORSE).indexOf(marks.toString());
                write(j<0?'?':"ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789".charAt(j));
                marks.setLength(0);
            }
            if(!on && run==(int)(5*unit))write(' ');
        }
        void serial(boolean high){
            double period=rate/(speed==45?45.45:(double)speed);
            int bits=k==Kind.RTTY?5:7;
            if(bit<0){
                if(mark&&!high){bit=0;word=0;until=period*.5;}
            }else if(--until<=0){
                until+=period;
                if(bit==0&&high){bit=-1;}
                else if(bit<=bits){
                    if(bit>0&&high)word|=1<<(bit-1);
                    bit++;
                }else{
                    if(high){
                        if(bits==7){if(word>=32&&word<127||word==10||word==13)write((char)word);}
                        else if(word==31||word==27)figures=word==27;
                        else if(word!=0)write((figures?FIG:LTR).charAt(word));
                    }
                    bit=-1;
                }
            }
            mark=high;
        }
        static int gray(double v){return 0xff000000|0x010101*(int)Math.min(255,Math.max(0,v*255));}
        double put(double i,double q){
            double power=Math.sqrt(i*i+q*q);
            env+=(power-env)*Math.min(1,1600.0/rate);
            peak=Math.max(env,peak*(1-0.8/rate));
            double angle=Math.atan2(q*prevI-i*prevQ,i*prevI+q*prevQ);
            prevI=i;prevQ=q;
            double hz=angle*rate/(2*Math.PI);
            freq+=Math.min(1,1800.0/rate)*(hz-freq);
            if(k==Kind.MORSE)cw(env>Math.max(.03,peak*.45));
            if(k==Kind.RTTY||k==Kind.ASCII)serial((freq>0)^invert);
            if(k==Kind.FAX){
                accum+=hz;samples++;clock+=speed*512.0;
                if(clock>=60.0*rate){
                    clock-=60.0*rate;
                    double v=.5+accum/samples/800;
                    image[line*512+pixel++]=gray(invert?1-v:v);
                    samples=0;accum=0;
                    if(pixel==512){pixel=0;line=(line+1)%240;}
                }
            }
            if(k==Kind.HELL){
                accum+=env;samples++;clock+=245;
                if(clock>=rate){
                    clock-=rate;
                    double v=accum/samples/Math.max(.03,peak);
                    int color=gray(invert?1-v:v);
                    image[(13-pixel)*240+line]=color;
                    image[(27-pixel)*240+line]=color;
                    accum=0;samples=0;
                    if(++pixel==14){pixel=0;line=(line+1)%240;}
                }
            }
            phase+=2*Math.PI*(k==Kind.FAX?1900:700)/rate;
            if(phase>Math.PI)phase-=2*Math.PI;
            return i*Math.cos(phase)-q*Math.sin(phase);
        }
        int[] snapshot(){
            if(image==null)return null;
            int[] out=new int[image.length];
            for(int y=0;y<(k==Kind.FAX?240:28);y++){
                int w=k==Kind.FAX?512:240;
                int src=k==Kind.FAX?(line+1+y)%240*512:y*240;
                int split=k==Kind.FAX?0:line;
                System.arraycopy(image,src+split,out,y*w,w-split);
                if(split>0)System.arraycopy(image,src,out,y*w+w-split,split);
            }
            return out;
        }
    }
    static final class ToneBank {
        final Kind k; final int size,rate;
        final double[] coeff,u,v;
        int n,last=-1,hits,shown=-1,gap;
        double power,dc;
        final StringBuilder text=new StringBuilder();
        static final int[] CC={1981,1124,1197,1275,1358,1446,1540,1640,1747,1860,2400,930,2247,991,2110,1055};
        static final int[] ZV={2400,1060,1160,1270,1400,1530,1670,1830,2000,2200,2800,810,970,885,2600,680};
        static final int[] DT={697,770,852,941,1209,1336,1477,1633};
        ToneBank(Kind k,int fs){
            this.k=k;rate=fs;size=fs/50;
            int[] tones=k==Kind.CCIR?CC:k==Kind.ZVEI?ZV:k==Kind.DTMF?DT:new int[]{100};
            coeff=new double[tones.length];u=new double[tones.length];v=new double[tones.length];
            for(int j=0;j<tones.length;j++)coeff[j]=2*Math.cos(2*Math.PI*tones[j]/fs);
        }
        int pick(int from,int to){
            double top=0,next=0;int index=-1;
            for(int j=from;j<to;j++){
                double e=u[j]*u[j]+v[j]*v[j]-coeff[j]*u[j]*v[j];
                if(e>top){next=top;top=e;index=j;}else next=Math.max(next,e);
            }
            return top>3*next && top>power*size*(k==Kind.DTMF?.09:k==Kind.WWV?.009:.2) && power>.001?index:-1;
        }
        void add(char c){text.append(c);if(text.length()>48)text.deleteCharAt(0);}
        double put(double x){
            dc+=100.0/rate*(x-dc);x-=dc;
            power+=x*x;
            for(int j=0;j<coeff.length;j++){
                double w=x+coeff[j]*u[j]-v[j];v[j]=u[j];u[j]=w;
            }
            if(++n==size){
                int code=pick(0,k==Kind.DTMF?4:u.length);
                if(k==Kind.DTMF){
                    int high=pick(4,8);
                    code=code>=0&&high>=4?code*4+high-4:-1;
                }
                if(k==Kind.WWV){
                    if(code==0)hits++;
                    else if(hits>0){
                        if(hits>=6&&hits<=44)add(hits<17?'0':hits<32?'1':'P');
                        hits=0;
                    }
                }else{
                    hits=code==last?hits+1:1;
                    last=code;
                    if(code<0){if(++gap>=2)shown=-1;}
                    else{
                        gap=0;
                        if(hits>=2&&shown!=code){
                            add((k==Kind.DTMF?"123A456B789C*0#D":"0123456789ABCDEF").charAt(code));
                            shown=code;
                        }
                    }
                }
                n=0;power=0;java.util.Arrays.fill(u,0);java.util.Arrays.fill(v,0);
            }
            return x;
        }
    }
    ToneBank tones;
    private double isbClock;
    private int inputRate;
    public float upper,lower;
    public boolean isbReady(){
        isbClock+=48000;
        if(isbClock<inputRate)return false;
        isbClock-=inputRate;return true;
    }
    private Reader reader;
    public int[] snapshot(){return reader==null?null:reader.snapshot();}
    private final Kind kind;
    private final double step, smoothing, alpha, beta, limit;
    private double prevI, prevQ;
    private final double hzScale;
    private double phase, speed, dc, level;
    public ExtraRx(Kind kind, int rate, int pitch) {
        this(kind,rate,pitch,1200);
    }
    public ExtraRx(Kind kind,int rate,int pitch,int baud) {
        this(kind,rate,pitch,baud,kind.defaultSpeed(),false);
    }
    public ExtraRx(Kind kind,int rate,int pitch,int baud,int speedSetting,boolean reverse) {
        inputRate=rate;
        if(kind==Kind.ISB)side=new Side();
        else if(kind.monitor())tones=new ToneBank(kind,rate);
        if(kind.reader())reader=new Reader(kind,rate,speedSetting,reverse);
        this.kind = kind;
        if(kind.digital()) symbols=new Symbols(kind,rate,baud);
        if(kind==Kind.SAU||kind==Kind.SAL||kind==Kind.USN||kind==Kind.LSN) side=new Side();
        double rad = 2 * Math.PI / rate;
        hzScale = 1 / rad;
        step = rad * pitch * (kind == Kind.CWR ? -1 : 1);
        smoothing = 1 - Math.exp(-rad * 16);
        double loop = rad * 35;
        alpha = 1.414 * loop;
        beta = loop * loop;
        limit = rad * 200;
    }
    // Returns PCM in signed 16-bit units. Output clipping stays in the shared audio path.
    public float next(float i, float q) {
        double y;
        if(kind==Kind.ISB){
            double a=side.next(i,q,true);
            double b=2*side.i[(side.pos+191)%384]-a;
            upper=(float)(a*125);lower=(float)(b*125);
            return (upper+lower)*.5f;
        }
        if(tones!=null){
            if(kind==Kind.WWV)y=tones.put(Math.hypot(i,q));
            else{
                double hz=Math.atan2(q*prevI-i*prevQ,i*prevI+q*prevQ)*hzScale;
                prevI=i;prevQ=q;
                y=tones.put(hz*.01);
            }
        }
        else if(reader!=null) y=reader.put(i,q);
        else if(kind.extended() && kind!=Kind.GFSK && kind!=Kind.GMSK){
            if(kind==Kind.OQPSK)symbols.offset(i,q);else symbols.put(i,q);
            y=symbols.audio;
        }
        else if(kind==Kind.USN || kind==Kind.LSN) {
            y=side.next(i,q,kind==Kind.USN);
        } else if(kind==Kind.ASK4 || kind==Kind.ASK8){
            symbols.put(i,q); y=symbols.audio;
        } else if(kind==Kind.PI4 || kind==Kind.D16 || kind==Kind.QAM16 || kind==Kind.DBPSK || kind==Kind.DQPSK || kind==Kind.D8PSK){
            symbols.put(i,q); y=symbols.audio;
        } else if (kind == Kind.CW || kind == Kind.CWR) {
            y = i * Math.cos(phase) - q * Math.sin(phase);
            phase += step;
        } else if (kind == Kind.FMN || kind == Kind.FSK || kind==Kind.FSK2 || kind==Kind.FSK4 || kind==Kind.FSK8 || kind==Kind.MSK || kind==Kind.GFSK || kind==Kind.GMSK) {
            // Successive IQ phase changes give instantaneous frequency.
            y = Math.atan2(q*prevI - i*prevQ, i*prevI + q*prevQ) * hzScale * 0.01;
            prevI = i;
            prevQ = q;
            if (i*i + q*q < 1e-8) y = 0;
            if(symbols!=null){
                if(kind==Kind.GFSK||kind==Kind.GMSK)symbols.shaped(y*100);
                else symbols.put(y*100,0);
                y=symbols.audio;
            }
        } else if (kind == Kind.AMN || kind == Kind.AMW || kind == Kind.ASK || kind==Kind.OOK) {
            y = Math.sqrt(i*i + q*q);
            if(kind==Kind.OOK){prevI+=smoothing*(y-prevI); symbols.put(y-prevI,0); y=symbols.audio;}
        } else {
            double c = Math.cos(phase), s = Math.sin(phase);
            y = i*c + q*s;
            double quad = q*c - i*s;
            // Costas phase detector removes sign reversals for suppressed carriers.
            double err = Math.atan2(quad, y);
            if (kind == Kind.PM) y = 20 * err;
            if(side!=null)y=side.next(y,quad,kind==Kind.SAU);
            if(kind==Kind.BPSK || kind==Kind.QPSK){
                symbols.put(y,quad);
                y=symbols.audio;
                if(kind==Kind.QPSK)err=Math.IEEEremainder(err-Math.PI/4,Math.PI/2);
            }
            if (kind == Kind.DSB || kind==Kind.BPSK) {
                if (err > Math.PI/2) err -= Math.PI;
                if (err < -Math.PI/2) err += Math.PI;
            }
            if (i*i + q*q > 1e-8) {
                speed = Math.max(-limit, Math.min(limit, speed + beta*err));
                phase += alpha*err;
            }
            phase += speed;
        }
        if (phase > Math.PI) phase -= 2*Math.PI;
        if (phase < -Math.PI) phase += 2*Math.PI;
        dc += smoothing*(y-dc);
        double ac = y-dc;
        level += smoothing*(Math.abs(ac)-level);
        return (float)(ac * Math.min(500, 3600 / Math.max(level, 0.001)));
    }
}
