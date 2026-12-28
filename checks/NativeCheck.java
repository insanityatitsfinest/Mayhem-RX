import com.rocketgod.mayhem.core.r433.RxSensors;
import java.util.*;

public class NativeCheck {
    static void require(boolean ok) { if (!ok) throw new AssertionError(); }
    static void packet(int id, String hex, int length, int repeats, String model) {
        byte[] one = HexFormat.of().parseHex(hex);
        byte[] bytes = new byte[6400];
        int[] sizes = new int[repeats];
        Arrays.fill(sizes, length);
        for (int i=0; i<repeats; i++) System.arraycopy(one,0,bytes,128*i,one.length);
        var rx = new RxSensors();
        int result = rx.read(id, repeats, sizes, new int[repeats], bytes);
        System.out.println(id+" returned "+result+" "+rx.frames);
        require(result>0 && model.equals(rx.frames.get(0).get("model")));
        if (id==399) require(Math.abs((Double)rx.frames.get(0).get("volume_m3")-629.1)<0.001);
        if (repeats > 1) {
            byte[] mismatch = bytes.clone();
            mismatch[6] ^= 1;
            require(new RxSensors().read(id,repeats,sizes,new int[repeats],mismatch)<=0);
        }
        for (int i=0; i<repeats; i++) bytes[i*128+6] ^= 128;
        rx = new RxSensors();
        require(rx.read(id, repeats, sizes, new int[repeats], bytes)<=0 && rx.frames.isEmpty());
    }
    public static void main(String[] args) {
        int[] ids = {391,399,401,402,405,406,407,408,409,410,412,421,423,425};
        for (int id: ids) {
            double[] t = new double[7];
            require(RxSensors.describe(id,t)!=null && t[1]>0 && t[3]>0);
            for (int n: new int[]{1,16,40,72,96,128,240,512,1024,1025}) {
                var rx = new RxSensors();
                require(rx.read(id,1,new int[]{n},new int[1],new byte[150])<=0 && rx.frames.isEmpty());
            }
            require(new RxSensors().read(id,2,new int[]{32,12},new int[2],new byte[3])<0);
        }
        packet(399,"aad391d3914716080091620000f7a2",120,1,"Baylan-UM1");
        packet(402,"a9383044b095527410a880",82,2,"Vion-C6500");
        packet(406,"aaaaaa2dd43152cd40170210ef4f",112,1,"FirstAlert-OneLink");
        StringBuilder encoded = new StringBuilder("555556");
        for (byte b: HexFormat.of().parseHex("9187740a5407581c65")) {
            int v = 0;
            for (int j=7;j>=0;j--) v = 4*v+1+((b>>j)&1);
            encoded.append(String.format("%04x",v));
        }
        packet(405,encoded.toString(),168,1,"Schrader-FSK");
        System.out.println("Native checks passed");
    }
}
