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
        MSK(4000, "Minimum shift keying · ±baud/4");
        public boolean digital(){return ordinal()>=BPSK.ordinal();}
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
        short[] out = new short[2*rate];
        boolean keyed = k == Kind.CW || k == Kind.CWR;
        double a = 0, b = 0;
        for (int n=0; n<out.length; n++) {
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
            if(k.digital()){
                int sym=n/40;
                int z=(sym*13+(sym/3)*7)%8;
                a=24;
                switch(k){
                    case BPSK -> theta=Math.PI*(z%2);
                    case QPSK -> theta=Math.PI/4+Math.PI/2*(z%4);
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
            double v = rx.next((float)(a*Math.cos(theta)), (float)(a*Math.sin(theta)));
            double fade = Math.min(1, Math.min(n, out.length-1-n)/1200.0);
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
        double pi,pq;
        final StringBuilder recent=new StringBuilder();
        Symbols(Kind k,int rate,int baud){this.k=k;this.rate=rate;this.baud=baud;}
        double audio;
        void put(double x,double y){
            for(int j=0;j<8;j++){si[j]+=x;sq[j]+=y;}
            clock+=8*baud;
            if(clock<rate)return;
            clock-=rate;
            double a=si[idx]*baud/rate, b=sq[idx]*baud/rate;
            si[idx]=sq[idx]=0;
            score[idx]+=0.06*(a*a+b*b-score[idx]);
            if(idx==best){
                double d=Math.atan2(b*pi-a*pq,a*pi+b*pq);
                pi=a;pq=b;
                int code=switch(k){
                    case DBPSK -> Math.abs(d)>Math.PI/2?1:0;
                    case DQPSK -> (int)Math.round(d*2/Math.PI)&3;
                    case D8PSK -> (int)Math.round(d*4/Math.PI)&7;
                    case QPSK -> (a<0?2:0)+(b<0?1:0);
                    case FSK4 -> Math.max(0,Math.min(3,(int)Math.round(1.5+a/1200)));
                    case FSK8 -> Math.max(0,Math.min(7,(int)Math.round(3.5+a/600)));
                    default -> a>0?1:0;
                };
                int levels=switch(k){case D8PSK,FSK8 -> 8;case QPSK,DQPSK,FSK4 -> 4;default -> 2;};
                audio=24.0*code/(levels-1)-12;
                recent.append((char)('0'+code));
                if(recent.length()>32)recent.deleteCharAt(0);
            }
            idx=(idx+1)%8;
            if(idx==0 && ++count%32==0){
                for(int j=0;j<8;j++)if(score[j]>score[best]*1.03)best=j;
            }
        }
    }
    private Symbols symbols;
    private Side side;
    public String readout(){return symbols==null?"":symbols.recent.toString();}
    private final Kind kind;
    private final double step, smoothing, alpha, beta, limit;
    private double prevI, prevQ;
    private final double hzScale;
    private double phase, speed, dc, level;
    public ExtraRx(Kind kind, int rate, int pitch) {
        this(kind,rate,pitch,1200);
    }
    public ExtraRx(Kind kind,int rate,int pitch,int baud) {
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
        if(kind==Kind.USN || kind==Kind.LSN) {
            y=side.next(i,q,kind==Kind.USN);
        } else if(kind==Kind.DBPSK || kind==Kind.DQPSK || kind==Kind.D8PSK){
            symbols.put(i,q); y=symbols.audio;
        } else if (kind == Kind.CW || kind == Kind.CWR) {
            y = i * Math.cos(phase) - q * Math.sin(phase);
            phase += step;
        } else if (kind == Kind.FMN || kind == Kind.FSK || kind==Kind.FSK2 || kind==Kind.FSK4 || kind==Kind.FSK8 || kind==Kind.MSK) {
            // Successive IQ phase changes give instantaneous frequency.
            y = Math.atan2(q*prevI - i*prevQ, i*prevI + q*prevQ) * hzScale * 0.01;
            prevI = i;
            prevQ = q;
            if (i*i + q*q < 1e-8) y = 0;
            if(symbols!=null){symbols.put(y*100,0); y=symbols.audio;}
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
