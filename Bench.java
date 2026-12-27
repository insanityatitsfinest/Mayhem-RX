// SPDX-License-Identifier: GPL-3.0-or-later
import com.rocketgod.mayhem.core.ExtraRx;
import static java.lang.Math.*;
import java.util.Random;

/** Reproducible detector-only benchmark. The text displayed is the last 32 symbols.
 * Compare it every 32 symbols, allowing one slip in the timing-bank index. */
class Bench {
    static final int FS=48000, BAUD=1200, SPS=FS/BAUD;
    static double accuracy(ExtraRx.Kind k, int offset, double sigma){
        int levels=switch(k){
            case D16,QAM16 -> 16;
            case D8PSK,ASK8,FSK8 -> 8;
            case QPSK,DQPSK,PI4,ASK4,FSK4 -> 4;
            default -> 2;
        };
        int matched=0,total=0;
        for(int trial=0;trial<4;trial++){
            Random seq=new Random(350+trial),noise=new Random(490+trial);
            var rx=new ExtraRx(k,FS,700,BAUD);
            double theta=0;
            StringBuilder reference=new StringBuilder();
            for(int n=0;n<1216;n++){
                int z=seq.nextInt(levels);
                reference.append(Character.forDigit(z,16));
                double amp=20, freq=0;
                switch(k){
                    case QAM16 -> {double x=6*(2*(z%4)-3),y=6*(2*(z/4)-3);theta=atan2(y,x);amp=hypot(x,y);}
                    case QPSK -> theta=atan2((z&1)>0?-1:1,z>=2?-1:1);
                    case BPSK -> theta=z==1?0:PI;
                    case FSK2,FSK4,FSK8,MSK -> {
                        double step=switch(k){case MSK->600;case FSK8->600;case FSK4->1200;default->2400;};
                        freq=(z-(levels-1)*.5)*step;
                    }
                    case OOK,ASK4,ASK8 -> amp=28.0*z/(levels-1);
                    default -> theta+=2*PI*z/levels+(k==ExtraRx.Kind.PI4?PI/4:0);
                }
                for(int j=0;j<SPS;j++){
                    theta+=2*PI*freq/FS;
                    double a=theta+2*PI*offset*(n*SPS+j)/FS;
                    double i=amp*cos(a)+sigma*noise.nextGaussian();
                    double q=amp*sin(a)+sigma*noise.nextGaussian();
                    if(n>0 || j>=trial*9)rx.next((float)i,(float)q);
                }
                if(n>=192 && (n+1)%32==0){
                    String actual=rx.readout();
                    int score=0;
                    for(int lag=0;lag<=1;lag++){
                        int ok=0;
                        for(int m=0;m<32;m++)if(reference.charAt(n-31+m-lag)==actual.charAt(m))ok++;
                        score=max(ok,score);
                    }
                    matched+=score;total+=32;
                }
            }
        }
        return 100.0*matched/total;
    }
    public static void main(String[] args){
        for(var k:ExtraRx.Kind.values())if(k.digital() && !k.extended()){
            System.out.printf(java.util.Locale.ROOT,"| %s | %.1f%% | %.1f%% | %.1f%% |%n", k,accuracy(k,0,0),accuracy(k,0,2),accuracy(k,25,2));
        }
    }
}
