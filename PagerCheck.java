import com.rocketgod.mayhem.core.pager.PagerText;
import com.rocketgod.mayhem.core.pager.Ambient;
import com.rocketgod.mayhem.core.pager.PagerPayload;
public class PagerCheck {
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
    public static void main(String[] args) {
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
        System.out.println("13 record checks passed");
        System.out.println("11 weather checks passed");
        System.out.println("14 payload checks passed");
        System.out.println("103 recovery and 8 display checks passed");
    }
}
