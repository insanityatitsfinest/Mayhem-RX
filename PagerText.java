package com.rocketgod.mayhem.core.pager;

/** Air-order 20-bit words. A negative word is an erasure, never payload. */
public final class PagerText {
    private static final String NUM = "0123456789*U -)(";

    public static String read(int[] words, int count, boolean numeric) {
        int width = numeric ? 4 : 7;
        StringBuilder out = new StringBuilder();
        boolean separator = false;
        for (int start = 0; start + width <= count * 20; start += width) {
            int value = 0;
            boolean lost = false;
            for (int i = 0; i < width; ++i) {
                int pos = start + i;
                int word = words[pos / 20];
                if (word < 0) { lost = true; break; }
                value |= ((word >>> (19 - pos % 20)) & 1) << i;
            }
            // Fill at the end disappears. An embedded delimiter must not discard later text.
            if (!lost && !numeric && (value == 0 || value == 3 || value == 4 || value == 23)) {
                separator = true;
                continue;
            }
            if (separator && out.length() > 0) out.append('\n');
            separator = false;
            if (lost) out.append('?');
            else if (numeric) out.append(NUM.charAt(value));
            else if (value == 9) out.append(' ');
            else if (value == 10 || value == 13 || (value >= 32 && value <= 126)) out.append((char)value);
        }
        String result = out.toString().replace("\r\n", "\n").replace('\r', '\n');
        int end = result.length();
        while (end > 0 && Character.isWhitespace(result.charAt(end-1))) --end;
        return result.substring(0, end);
    }

    private static final java.util.regex.Pattern DAMAGE =
        java.util.regex.Pattern.compile("\\?{2,}|<…>| …$");
    private static final java.util.regex.Pattern HEX =
        java.util.regex.Pattern.compile("(?i)(?:[0-9a-f]{6,}\\s+){2,}[0-9a-f]{6,}");

    public static String preview(String text, boolean partial) {
        return partial ? DAMAGE.matcher(text).replaceAll("[gap]").trim() : text;
    }

    // Display hint only. Do not mutate the decoded payload or infer encryption.
    public static boolean readable(String text, boolean partial) {
        if(Ambient.decode(text)!=null) return true;
        String s = (partial ? DAMAGE.matcher(text).replaceAll(" ") : text).trim();
        if (s.isEmpty() || HEX.matcher(s).matches()) return false;
        int good = 0, unusual = 0, letters = 0, spaces = 0;
        for (int i=0; i<s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isLetterOrDigit(c)) { letters++; good++; }
            else if (Character.isWhitespace(c)) { spaces++; good++; }
            else if (".,:;!?-/()#@'\"&[]<>%+=_".indexOf(c)>=0) good++;
            else unusual++;
        }
        if (spaces==0 && s.length()>=32 && !s.contains("://") &&
            !s.matches("[\\w.+%-]+@[\\w.-]+\\.[A-Za-z]{2,}")) return false;
        if (spaces>=2 && unusual>=3 && s.replace("*","").matches("[\\p{L}\\p{N}\\s.,:;!?/()#@'&%+=_-]+")
            && letters*2>s.length()) return true;
        return letters > 0 && good*100 >= s.length()*90 && unusual < 3 &&
               (s.length()<36 || spaces>0 || s.contains("@") || s.contains("://"));
    }
}
