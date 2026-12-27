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
}
