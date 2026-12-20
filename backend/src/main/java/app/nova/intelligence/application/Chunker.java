package app.nova.intelligence.application;

import java.util.ArrayList;
import java.util.List;

/** Splits document text into overlapping chunks, preferring paragraph and sentence boundaries. */
public final class Chunker {

    private Chunker() {}

    public static final int TARGET = 1000;
    public static final int OVERLAP = 150;
    public static final int MAX_CHUNKS = 300;

    public static List<String> split(String text) {
        List<String> out = new ArrayList<>();
        if (text == null) return out;
        String t = text.replace("\r\n", "\n").replaceAll("[ \\t\\x0B\\f]+", " ").replaceAll("\n{3,}", "\n\n").strip();
        int start = 0;
        while (start < t.length() && out.size() < MAX_CHUNKS) {
            int end = Math.min(t.length(), start + TARGET);
            if (end < t.length()) {
                int cut = lastBreak(t, start + TARGET / 2, end);
                if (cut > start) end = cut;
            }
            String piece = t.substring(start, end).strip();
            if (!piece.isEmpty()) out.add(piece);
            if (end >= t.length()) break;
            int next = end - OVERLAP;
            // Start the overlap at a word boundary so chunks don't begin mid-word.
            int space = t.indexOf(' ', Math.max(next, start + 1));
            start = (space > 0 && space < end) ? space + 1 : end;
        }
        return out;
    }

    private static int lastBreak(String t, int from, int to) {
        int p = t.lastIndexOf("\n\n", to);
        if (p >= from) return p + 2;
        for (String s : new String[] {". ", "? ", "! ", "\n"}) {
            int q = t.lastIndexOf(s, to - 1);
            if (q >= from) return q + s.length();
        }
        int w = t.lastIndexOf(' ', to);
        return w >= from ? w + 1 : to;
    }
}
