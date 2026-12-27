import com.rocketgod.mayhem.core.pager.PagerText;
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
        System.out.println("103 recovery and 8 display checks passed");
    }
}
