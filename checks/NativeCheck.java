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
            mismatch[id==412 ? 3 : 6] ^= 1;
            require(new RxSensors().read(id,repeats,sizes,new int[repeats],mismatch)<=0);
        }
        for (int i=0; i<repeats; i++) bytes[i*128+(id==412 ? 3 : 6)] ^= 128;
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
        packet(391,"aaa656595a65aa999999a9a6a59a5565",128,1,"PowerSmart-Remote");
        packet(401,"2dd408425554544f4e540d0b1a",104,1,"Malibu-SurfBand");
        packet(407,"aa95565956665556595a65666965555556",136,2,"ValveCap-Solar");
        packet(408,"575401020304051d00500050005000500050005000000000ce90",208,1,"ThermoMaven-WTP");
        packet(409,"aacb8981c480040ac09d12",88,1,"Davis-VantagePro2");
        packet(410,"bf27abfb7e893e20",60,1,"Davis-VantagePro1");
        packet(412,"3280cb532a",40,3,"Vocoo-6202");
        packet(421,"eeddff7700bff9ff",64,3,"TFA-303252");
        packet(423,"5696a5aa56595a65659a696555556599a95a",144,1,"Careud-M3BWI");
        packet(425,"a99a6999a95aa596a9966995955aa99a80",130,2,"Telco-Remote");
        System.out.println("Native checks passed");
    }
}
