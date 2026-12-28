import com.rocketgod.mayhem.core.pager.PagerText;
import com.rocketgod.mayhem.core.pager.Ambient;
import com.rocketgod.mayhem.core.pager.PagerPayload;
import com.rocketgod.mayhem.core.pager.PagerCipher;
import java.util.Arrays;
import java.util.Base64;
public class PagerCheck {
    static byte[] hex(String s) {
        byte[] out = new byte[s.length()/2];
        for (int i=0; i<out.length; i++) out[i] = (byte)Integer.parseInt(s.substring(2*i,2*i+2),16);
        return out;
    }
    static String hexOut(byte[] b) {
        StringBuilder s = new StringBuilder();
        for (byte x : b) s.append(String.format("%02X", x & 255));
        return s.toString();
    }
    static int[] pack(String s) {
        int[] words = new int[(s.length()*7+19)/20];
        for (int p=0; p<s.length()*7; ++p)
            words[p/20] |= ((s.charAt(p/7) >> (p%7)) & 1) << (19-p%20);
        return words;
    }
    static void check(String expected, int[] words, boolean num) {
        String actual = PagerText.read(words, words.length, num);
        if (!expected.equals(actual)) throw new AssertionError(actual);
    }
    public static void main(String[] args) throws Exception {
        if(!PagerPayload.detect("010203 000000 123456 1FFFFF").equals("FLEX") ||
           !PagerPayload.detect("DEADBEEF").equals("Hex") || !PagerPayload.detect("000000 123456").startsWith("Choose") ||
           !PagerPayload.labInput("SGVsbG8=","Detect","Auto").contains("Hello"))throw new AssertionError("Detection");
        String testPage = "TEST PAGE\nAfternoon service is complete.";
        int[] packed=pack(testPage+"\004\004");
        if (!PagerText.numericReview(PagerText.read(packed,packed.length,true)).endsWith(testPage) ||
            PagerText.numericReview("12345".repeat(14)).contains("candidate")) throw new AssertionError("function zero");
        check("A\nB\nC", pack("A\r\nB\003C\000"), false);
        check("00000?????00000", new int[]{0,-1,0}, true);
        String text = "ABCDEFGHIJKLMNOPQRSTUVWXYZ".repeat(70);
        check(text, pack(text), false);
        for (int k=0;k<100;k++) {
            int[] words = pack(text);
            words[k] = -1;
            int first = k*20/7, end = ((k+1)*20+6)/7;
            check(text.substring(0,first)+"?".repeat(end-first)+text.substring(end),words,false);
        }
        String damaged = "Meeting at noon ???x #????????? tomorrow";
        if (!PagerText.preview(damaged,true).equals("Meeting at noon [gap]x #[gap] tomorrow") ||
            !PagerText.preview("Really???",false).equals("Really???") ||
            !PagerText.readable(damaged,true) ||
            !PagerText.readable("From:<test@example.org>\nSubj:Ready [42]",false) ||
            !PagerText.readable("TEST PAGE #1234",false) ||
            PagerText.readable("?>[9{Q^a|7}< Xy}~<R+z$?__\\\\]!",false) ||
            PagerText.readable("AAAAAA 012345 0BA910",false) ||
            PagerText.readable("????????????",true)) throw new AssertionError("Pager preview");
        for(String input:new String[]{"SGVsbG8=", "SGVsbG8", "48656c6c6f", "48 65 6C 6C 6F", "87cURDZ", "<~87cURDZ~>",
            "01001000 01100101 01101100 01101100 01101111", "1B32C8 0037EC", "0C6548 037B63", "FFFE480065006C006C006F00"}) {
            if (!PagerPayload.inspect(input,false).contains("Hello")) throw new AssertionError(input);
        }
        if (!PagerPayload.inspect("1B32C8 ??????",true).contains("Missing bits") ||
            !PagerPayload.inspect("000000",true).contains("No readable") ||
            !PagerPayload.inspect("FF80",false).contains("No readable") ||
            !PagerPayload.inspect("x".repeat(4097),false).contains("Limit")) throw new AssertionError("payload");
        String bundle = "~<!12!JBXSXPWPVRWSA(###TSTJBXSXPWPVRWSA(###ABC";
        if (!Ambient.decode(bundle).contains("ABC") || !Ambient.decode(bundle).contains("Day 5") ||
            Ambient.decode(bundle.substring(0,bundle.length()-1))!=null ||
            PagerText.readable("12345?@e8=JzX3b@c22e23>xwbc@d77?af52",false) ||
            !PagerText.readable("** TEST PAGE ** SAMPLE STATUS OK",false)) throw new AssertionError("bundle and data");
        String shortPage = "~&=-&JBXSXPWPVRWSA(###TST [54]";
        String forecast = PagerPayload.inspect(shortPage,false);
        if (!forecast.contains("28°F") || !forecast.contains("Sat  47 / 34") ||
            !forecast.contains("Wed  45 / 34") || !PagerText.readable(shortPage,false) ||
            !Ambient.decode("~G1!+&TXSXPWPVRWSA(###Example TX . [04]").contains("Sat  47 / 34") ||
            !Ambient.decode("~'=.&ABC~+=.&JBXSXPWPVRWSA(###extra").contains("ABC") ||
            !Ambient.decode(shortPage.replace("JB","PD")).contains("current unknown") ||
            !Ambient.decode("~&=-!ZBkbicecfbfb!!!!!TST").contains("Mon  85 / 64") ||
            Ambient.decode("~&=-&JBXSX")!=null || Ambient.decode("~&=-&JB??????????!!!!!TST")!=null ||
            Ambient.decode("~'=.&ABC~+=-&JBXSXPWPVRWSA(###extra")!=null) throw new AssertionError("weather");
        String record = "~&=+&OB\\Y]Y]Y]Z]YP&'&'XYZ [88]";
        String log = "FLEX 6400 frame CAP 0000000012 ALPHA PARTIAL: " + record;
        String parsed=PagerPayload.logLine(log);
        if(!parsed.contains("43°F") || !parsed.contains("Sat  55 / 46") ||
            !parsed.contains("Wed  57 / 46") || !parsed.contains("PARTIAL") ||
            parsed.contains("~&=") || !PagerText.readable(record,true) ||
            !PagerPayload.inspect("result\n\nOriginal\n"+record,false).contains("XYZ") ||
            !PagerPayload.inspect(record+"\n"+shortPage,false).contains("TST") ||
            !PagerPayload.inspect(record.replace("'","’"),false).contains("43°F") ||
            !PagerPayload.inlineText("48656C6C6F [54]").contains("Hello") ||
            !PagerPayload.inlineText("SGVsbG8= [41]").contains("Hello") ||
            !PagerPayload.inspect("old info\n\nOriginal\nSGVsbG8=",false).contains("Hello") ||
            !PagerPayload.logLine("FLEX 6400 frame CAP 0000000012 BIN: 0C6548 037B63").contains("Hello"))
            throw new AssertionError("record handling");
        byte[] aesKey = hex("2b7e151628aed2a6abf7158809cf4f3c");
        PagerCipher.Result nist = PagerCipher.decrypt(hex("3ad77bb40d7a3660a89ecaf32466ef97"), "AES-ECB", aesKey, new byte[0]);
        if (!Arrays.equals(nist.bytes, hex("6bc1bee22e409f96e93d7e117393172a"))) throw new AssertionError("AES ECB vector");
        byte[] key16 = hex("00112233445566778899AABBCCDDEEFF"), iv16 = hex("0F1E2D3C4B5A69788796A5B4C3D2E1F0");
        byte[] key24 = hex("00112233445566778899AABBCCDDEEFF0102030405060708"), iv8 = hex("0F1E2D3C4B5A6978");
        byte[] plain = "Secret page: meet at 9".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        for (String cipherMode : new String[]{"AES-CBC","AES-CTR","AES-ECB","AES-GCM","AES-CFB","AES-OFB"}) {
            byte[] iv = cipherMode.equals("AES-ECB") ? new byte[0] : (cipherMode.equals("AES-GCM") ? hex("0102030405060708090A0B0C") : iv16);
            PagerCipher.Result e = PagerCipher.encrypt(plain, cipherMode, key16, iv);
            PagerCipher.Result d = PagerCipher.decrypt(e.bytes, cipherMode, key16, iv);
            if (!Arrays.equals(plain, d.bytes)) throw new AssertionError("cipher " + cipherMode);
        }
        try {
            PagerCipher.encrypt(plain, "AES-GCM", key16, new byte[0]);
            throw new AssertionError("GCM encryption accepted an empty nonce");
        } catch (IllegalArgumentException ex) {
            if (!ex.getMessage().contains("explicit")) throw new AssertionError("GCM nonce message");
        }
        PagerCipher.Result triple = PagerCipher.encrypt(plain, "3DES-CBC", key24, iv8);
        if (!Arrays.equals(plain, PagerCipher.decrypt(triple.bytes, "3DES-CBC", key24, iv8).bytes)) throw new AssertionError("3DES");
        PagerCipher.Result triple2 = PagerCipher.encrypt(plain, "3DES-CBC", key16, iv8);
        if (!Arrays.equals(plain, PagerCipher.decrypt(triple2.bytes, "3DES-CBC", key16, iv8).bytes)) throw new AssertionError("2-key 3DES");
        PagerCipher.Result enc = PagerCipher.encrypt(plain, "AES-CBC", key16, iv16);
        String dec = PagerPayload.labDecrypt(hexOut(enc.bytes), "Hex", "Auto", "AES-CBC", hexOut(key16), hexOut(iv16));
        if (!dec.contains("Secret page: meet at 9") || !dec.contains("Decrypted · AES-128-CBC")) throw new AssertionError("lab decrypt");
        String b64key = Base64.getEncoder().encodeToString(key16);
        if (!PagerPayload.labDecrypt(Base64.getEncoder().encodeToString(enc.bytes), "Base64", "Auto", "AES-CBC", b64key, Base64.getEncoder().encodeToString(iv16)).contains("Secret page"))
            throw new AssertionError("lab decrypt base64");
        if (!PagerPayload.labDecrypt(hexOut(enc.bytes), "Detect", "Auto", "AES-CBC", hexOut(key16), hexOut(iv16)).contains("Secret page"))
            throw new AssertionError("lab decrypt detect");
        String wrong = PagerPayload.labDecrypt(hexOut(enc.bytes), "Hex", "Auto", "AES-CBC", hexOut(hex("FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFF")), hexOut(iv16));
        if (wrong.contains("Secret page") || !wrong.contains("Decrypted · AES-128-CBC")) throw new AssertionError("wrong key");
        if (!PagerPayload.labDecrypt(hexOut(enc.bytes), "Hex", "Auto", "AES-CBC", "", "").contains("Enter a key") ||
            !PagerPayload.labDecrypt(hexOut(enc.bytes), "Hex", "Auto", "AES-CBC", "0011", "").contains("AES needs") ||
            !PagerPayload.labDecrypt(hexOut(enc.bytes), "Hex", "Auto", "AES-CBC", hexOut(key16), "00").contains("16-byte IV") ||
            !PagerPayload.labDecrypt("00", "Hex", "Auto", "AES-GCM", hexOut(key16), "").contains("tag")) throw new AssertionError("cipher errors");
        System.out.println("AES, 3DES and payload decryption checks passed");
        System.out.println("13 record checks passed");
        System.out.println("11 weather checks passed");
        System.out.println("14 payload checks passed");
        System.out.println("103 recovery and 8 display checks passed");
    }
}
