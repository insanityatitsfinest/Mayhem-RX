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
        System.out.println("103 pager checks passed");
    }
}
