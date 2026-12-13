package kz.medbox.core;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Splits a long leaflet section into pieces that fit an embedding model's input limit.
 * Embedding APIs may silently truncate over-long input, so everything after the limit would never be searchable
 * (DECISIONS.md, 16 Nov: "long sections must be split before embedding"). Splits at line breaks and sentence ends,
 * never inside a word, and never drops or changes text: the pieces joined by spaces contain every word, in order.
 */
public final class TextChunker {

    private TextChunker() {}

    private static final Pattern BOUNDARY = Pattern.compile("(?<=[.!?;])\\s+|\\s*\\n+\\s*");

    public static List<String> split(String text, int maxChars) {
        if (maxChars < 50) throw new IllegalArgumentException("maxChars must be at least 50");
        if (text == null || text.isBlank()) return List.of();
        String t = text.strip();
        if (t.length() <= maxChars) return List.of(t);

        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        for (String piece : pieces(t, maxChars)) {
            if (cur.length() > 0 && cur.length() + 1 + piece.length() > maxChars) {
                out.add(cur.toString());
                cur.setLength(0);
            }
            if (cur.length() > 0) cur.append(' ');
            cur.append(piece);
        }
        if (cur.length() > 0) out.add(cur.toString());
        return out;
    }

    /** Sentences / lines; any piece still longer than maxChars is cut at whitespace. */
    private static List<String> pieces(String text, int maxChars) {
        List<String> out = new ArrayList<>();
        for (String p : BOUNDARY.split(text)) {
            String s = p.strip();
            if (s.isEmpty()) continue;
            while (s.length() > maxChars) {
                int cut = s.lastIndexOf(' ', maxChars);
                if (cut <= 0) cut = maxChars; // a single "word" longer than the limit: hard cut, nothing else possible
                out.add(s.substring(0, cut).strip());
                s = s.substring(cut).strip();
            }
            if (!s.isEmpty()) out.add(s);
        }
        return out;
    }
}
