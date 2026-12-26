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
            short[] clip=ExtraRx.preview(k,700); long energy=0; for(short sample:clip) energy+=sample*sample;
            if(clip.length!=96000 || energy<10000000 || clip[0]!=0 || clip[95999]!=0) throw new AssertionError("clip");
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
}
