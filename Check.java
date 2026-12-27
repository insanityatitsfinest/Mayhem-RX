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
            short[] clip=ExtraRx.preview(k,700); long energy=0; for(short sample:clip) energy+=sample*sample;
            if(clip.length!=96000 || energy<10000000 || clip[0]!=0 || clip[95999]!=0) throw new AssertionError("clip");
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
        int levels=switch(k){case QPSK,DQPSK,FSK4->4;case D8PSK,FSK8->8;default->2;};
        double angle=0;
        int last=-1;
        StringBuilder bits=new StringBuilder();
        java.util.Random rand=new java.util.Random(73);
        int code=0;
        for(int n=0;n<fs;n++){
            int idx=(int)((long)n*baud/fs);
            if(idx!=last){code=rand.nextInt(levels);bits.append(code);last=idx; angle+=2*PI*code/levels;}
            double amp=24;
            switch(k){
                case BPSK->angle=code==1?0:PI;
                case QPSK->angle=atan2((code&1)>0?-1:1,code>=2?-1:1);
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
}
