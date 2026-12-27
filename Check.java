import com.rocketgod.mayhem.core.ExtraRx;
import static java.lang.Math.*;
class Check {
    public static void main(String[] args) {
        for(var k:new ExtraRx.Kind[]{ExtraRx.Kind.ASK, ExtraRx.Kind.FSK}) {
            var demod = new ExtraRx(k,48000,700);
            double phase=0;
            int correct=0;
            for(int n=0;n<48000;n++){
                int sign=(n/24)%2==0?1:-1;
                phase+=2*PI*sign*1500/48000;
                double amp=k==ExtraRx.Kind.ASK && sign<0?0:24;
                double v=demod.next((float)(amp*cos(phase)),(float)(amp*sin(phase)));
                if(n>=24000 && sign*v>0) correct++;
            }
            if(correct!=24000) throw new AssertionError(k+" transitions "+correct);
        }
        for(int rate:new int[]{48000,50000,51200}) for(var k:ExtraRx.Kind.values()){
            if(k==ExtraRx.Kind.MPX){stereo(rate*5);continue;}
            if(k.monitor()){monitor(k,rate);continue;}
            short[] clip=ExtraRx.preview(k,700); long energy=0; for(short sample:clip) energy+=sample*sample;
            if(clip.length!=96000 || energy<10000000 || clip[0]!=0 || clip[95999]!=0) throw new AssertionError("clip");
            if(k.reader()){reader(k,rate);continue;}
            if(k.extended()){for(int b:new int[]{300,600,1200,2400})extended(k,rate,b);continue;}
            if(k.digital()){for(int baud:new int[]{300,600,1200,2400})digital(k,rate,baud);continue;}
            if(k==ExtraRx.Kind.USN||k==ExtraRx.Kind.LSN||k==ExtraRx.Kind.SAU||k==ExtraRx.Kind.SAL){side(k,rate);continue;}
            var rx = new ExtraRx(k,rate,700);
            double x=0,y=0,p=0;
            for(int n=0;n<rate;n++){
                double t=2*PI*n/rate, tone=sin(950*t);
                boolean cw=k==ExtraRx.Kind.CW || k==ExtraRx.Kind.CWR;
                double amp=cw?24:k==ExtraRx.Kind.DSB?24*tone:24+12*tone;
                double ph=(cw?80:15)*t+1.1;
                if(k==ExtraRx.Kind.PM || k==ExtraRx.Kind.FMN || k==ExtraRx.Kind.FSK) amp=24;
                if(k==ExtraRx.Kind.PM) ph+=0.7*tone;
                if(k==ExtraRx.Kind.FMN || k==ExtraRx.Kind.FSK) ph-=1250.0/950*cos(950*t);
                double v=rx.next((float)(amp*cos(ph)),(float)(amp*sin(ph)));
                if(n>=rate/2){
                    double a=t*(cw?(k==ExtraRx.Kind.CW?780:620):950);
                    x+=v*cos(a); y+=v*sin(a); p+=v*v;
                }
            }
            double purity=4*(x*x+y*y)/(rate*p);
            if(!(purity>0.98)) throw new AssertionError(k+" "+rate+" "+purity);
            System.out.println(k+" "+rate+" "+purity);
        }
    }
    static void stereo(int fs){
        for(int sign:new int[]{1,-1}){
            var rx=new ExtraRx.Stereo(fs);
            double wanted=0,leak=0;
            int count=0;
            for(int n=0;n<fs;n++){
                double t=2*PI*n/fs, pilot=19000*t+0.67;
                if(rx.feed(.09*sin(pilot)+.3*sin(1000*t)*(1+sign*sin(2*pilot)))){
                    count++;
                    if(n>fs/2){wanted+=pow(sign==1?rx.left:rx.right,2);leak+=pow(sign==1?rx.right:rx.left,2);}
                }
            }
            if(count!=48000||!(wanted>1e8&&wanted>1000*leak))throw new AssertionError("stereo "+wanted+" "+leak);
        }
    }
    static void side(ExtraRx.Kind k,int fs){
        int sign=(k==ExtraRx.Kind.USN||k==ExtraRx.Kind.SAU)?1:-1;
        var rx=new ExtraRx(k,fs,700);
        double a=0,b=0,c=0,d=0;
        for(int n=0;n<fs;n++){
            double t=2*PI*n/fs;
            double carrier=k==ExtraRx.Kind.SAU||k==ExtraRx.Kind.SAL?80:0;
            double v=rx.next((float)(carrier+8*cos(900*t)+8*cos(1600*t)),(float)(sign*8*(sin(900*t)-sin(1600*t))));
            if(n>fs/2){a+=v*sin(900*t);b+=v*cos(900*t);c+=v*sin(1600*t);d+=v*cos(1600*t);}
        }
        if(!(a*a+b*b>100*(c*c+d*d)))throw new AssertionError(k+" side");
    }
    static void digital(ExtraRx.Kind k,int fs,int baud){
        var rx=new ExtraRx(k,fs,700,baud);
        int levels=switch(k){case QAM16,D16->16;case ASK4,PI4,QPSK,DQPSK,FSK4->4;case ASK8,D8PSK,FSK8->8;default->2;};
        double angle=0;
        int last=-1;
        StringBuilder bits=new StringBuilder();
        java.util.Random rand=new java.util.Random(73);
        int code=0;
        for(int n=0;n<fs;n++){
            int idx=(int)((long)n*baud/fs);
            if(idx!=last){code=rand.nextInt(levels);bits.append(Character.forDigit(code,16));if(k==ExtraRx.Kind.PI4)angle+=PI/4;last=idx; angle+=2*PI*code/levels;}
            double amp=24;
            switch(k){
                case BPSK->angle=code==1?0:PI;
                case QPSK->angle=atan2((code&1)>0?-1:1,code>=2?-1:1);
                case ASK4,ASK8->{angle=0;amp=code*4;}
                case QAM16->{double x=6*(2*(code%4)-3),y=6*(2*(code/4)-3);angle=atan2(y,x);amp=hypot(x,y);}
                case OOK->{angle=0;amp=24*code;}
                case FSK2,FSK4,FSK8,MSK->{
                    double step=switch(k){case MSK->baud/2.0;case FSK8->600;case FSK4->1200;default->2400;};
                    if(idx>0 && n>0 && (long)(n-1)*baud/fs!=idx) angle-=2*PI*code/levels;
                    angle+=2*PI*(code-(levels-1)*.5)*step/fs;
                }
                default->{}
            }
            rx.next((float)(amp*cos(angle)),(float)(amp*sin(angle)));
        }
        if(!bits.substring(bits.length()-35).contains(rx.readout())||rx.readout().length()!=32)
            throw new AssertionError(k+" "+fs+" "+baud+" "+rx.readout()+" "+bits.substring(bits.length()-35));
    }
    static void reader(ExtraRx.Kind k,int fs){
        var rx=new ExtraRx(k,fs,700);
        double phase=0;
        for(int n=0;n<fs*3;n++){
            double t=n/(double)fs, amp=24, hz=0;
            if(k==ExtraRx.Kind.MORSE){
                String pattern="1010100011101110111000101010000000";
                int pos=(int)(t/.06);
                if(pos>=pattern.length()||pattern.charAt(pos)=='0')amp=0;
            }else if(k==ExtraRx.Kind.FAX) hz=t%0.5<.25?-400:400;
            else if(k==ExtraRx.Kind.HELL) amp=(int)(t*17.5)%2==0?24:0;
            else {
                int bits=k==ExtraRx.Kind.RTTY?5:7;
                int tick=(int)(t*(bits==5?45.45:110)), j=tick%(bits+3);
                int code=bits==5?new int[]{5,16,3,27,23,19,1,31}[tick/8%8]:"RADIO ".charAt(tick/10%6);
                hz=j==0||j==bits+2||j>1&&(code>>(j-2)&1)==1?85:-85;
            }
            phase+=2*PI*hz/fs;
            rx.next((float)(amp*cos(phase)),(float)(amp*sin(phase)));
        }
        if(rx.snapshot()!=null){
            int[] img=rx.snapshot();
            long bright=java.util.Arrays.stream(img).filter(a->(a&255)>200).count();
            long dark=java.util.Arrays.stream(img).filter(a->(a&255)<20).count();
            if(bright<100||dark<100)throw new AssertionError(k+" "+bright+" "+dark);
        }else{
            String expected=k==ExtraRx.Kind.MORSE?"SOS":k==ExtraRx.Kind.RTTY?"STA123":"RADIO";
            if(!rx.readout().contains(expected))throw new AssertionError(k+" "+rx.readout());
        }
    }
    static void extended(ExtraRx.Kind k,int fs,int baud){
        var rx=new ExtraRx(k,fs,700,baud);
        int[] codes=new RandomStream(baud,k.levels()).data;
        StringBuilder expected=new StringBuilder();
        double phase=0;
        for(int j:codes){
            if(k.levels()>16)expected.append(Character.forDigit(j>>4,16));
            expected.append(Character.forDigit(j&15,16));
        }
        for(int n=0;n<fs;n++){
            double u=(double)n*baud/fs;
            int j=codes[(int)u];
            double x=0,y=0;
            switch(k){
                case PAM4 -> x=8*(2*j-3);
                case PSK8 -> {x=20*cos(j*PI/4);y=20*sin(j*PI/4);}
                case OQPSK -> {x=j>=2?-16:16;y=(codes[(int)max(0,u-.5)]&1)!=0?-16:16;}
                case APSK -> {double r=j<4?10:28.5, a=j<4?j*PI/2:(j-4)*PI/6; x=r*cos(a);y=r*sin(a);}
                case GFSK,GMSK -> {
                    double f=0,w=0;
                    for(int t=-8;t<=8;t++){
                        double g=exp(-.5*pow(t/2.2,2));
                        f+=g*(2*codes[(int)max(0,min(baud-1,u+t*.1))]-1);w+=g;
                    }
                    phase+=2*PI*f/w*(k==ExtraRx.Kind.GMSK?baud/4.0:1200)/fs;
                    x=24*cos(phase);y=24*sin(phase);
                }
                default -> {int width=k.width();x=2*(2*(j%width)-width+1);y=2*(2*(j/width)-k.levels()/width+1);}
            }
            rx.next((float)x,(float)y);
        }
        String tail=expected.substring(expected.length()-40);
        if(!tail.contains(rx.readout())||rx.readout().length()!=32)throw new AssertionError(k+" "+fs+" "+baud+" "+tail+" "+rx.readout());
    }
    static final class RandomStream{
        final int[] data;
        RandomStream(int n,int levels){data=new java.util.Random(45).ints(n,0,levels).toArray();}
    }
    static void monitor(ExtraRx.Kind k,int rate){
        var rx=new ExtraRx(k,rate,700);
        double phase=0, wanted=0, leak=0;
        for(int n=0;n<rate*3;n++){
            double t=n/(double)rate,w=2*PI*t;
            int idx=(int)(t*5)%5;
            if(k==ExtraRx.Kind.WWV){
                rx.next((float)(24+(t%1<.2+.3*(int)t?6*sin(w*100):0)),0);
            }else if(k==ExtraRx.Kind.ISB){
                double a=t<1?900:-1700;
                rx.next((float)(20*cos(w*a)),(float)(20*sin(w*a)));
                if(t%1>.1){wanted+=pow(t<1?rx.upper:rx.lower,2);leak+=pow(t<1?rx.lower:rx.upper,2);}
            }else{
                double tone=k==ExtraRx.Kind.DTMF?.5*(sin(w*770)+sin(w*1336)):
                    sin(w*(k==ExtraRx.Kind.CCIR?new int[]{1124,1197,1275,1358,1446}:new int[]{1060,1160,1270,1400,1530})[idx]);
                phase+=2*PI*(t*5%1<.7?1500*tone:0)/rate;
                rx.next((float)(24*cos(phase)),(float)(24*sin(phase)));
            }
        }
        if(k==ExtraRx.Kind.ISB){if(!(wanted>1000*leak))throw new AssertionError("ISB");}
        else if(!rx.readout().contains(k==ExtraRx.Kind.WWV?"01P":k==ExtraRx.Kind.DTMF?"555":"12345"))
            throw new AssertionError(k+" "+rx.readout());
        if(ExtraRx.preview(k,700).length!=(k==ExtraRx.Kind.ISB?192000:96000))throw new AssertionError(k);
    }
}
