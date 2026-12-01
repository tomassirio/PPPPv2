package dev.pppp.service.game;

import dev.pppp.config.PpppProperties.Brand;
import java.util.ArrayList;
import java.util.List;

/** pppp.brand's words in ROM text: letters, digits and spaces only, and Oak's paragraphs wrapped to fit. */
final class RomText {
    private RomText() {}

    /** At most this many tiles of a brand word go into a text box. */
    static final int WORD = 12;

    /** s with only letters, digits and spaces, at most max long; fallback when nothing is left. */
    static String word(String s, int max, String fallback) {
        String w = s == null ? "" : s.replaceAll("[^A-Za-z0-9 ]", "").strip();
        w = w.substring(0, Math.min(max, w.length())).strip();
        return w.isEmpty() ? fallback : w;
    }

    /** s with only what Oak's texts can write (letters, digits, space and ( ) ' - ? ! . ,), at most max long; may be empty. */
    static String phrase(String s, int max) {
        String p = s == null ? "" : s.replaceAll("[^A-Za-z0-9 ()'\\-?!.,]", "").strip();
        return p.substring(0, Math.min(max, p.length())).strip();
    }

    static String name(Brand b) {
        return word(b.name(), WORD, "PPPPv2");
    }

    static String player(Brand b) {
        return word(b.player(), WORD, "Pib");
    }

    static String players(Brand b) {
        return word(b.players(), WORD, "Pibs");
    }

    /** Tiles a line takes: '#' is POKé (4), '@' ends the string (0). */
    static int width(String line) {
        int w = 0;
        for (char c : line.toCharArray()) w += c == '#' ? 4 : c == '@' ? 0 : 1;
        return w;
    }

    /**
     * Each paragraph ('\f') of text whose lines ('\n' first break, '~' the scrolling ones) are all within width is
     * kept as it is; one with a longer line is wrapped again at spaces (and after "-" that ended a line).
     */
    static String wrap(String text, int width) {
        List<String> out = new ArrayList<>();
        for (String para : text.split("\f", -1)) {
            boolean fits = true;
            for (String line : para.split("[\n~]")) fits &= width(line) <= width;
            if (fits) {
                out.add(para);
                continue;
            }
            StringBuilder b = new StringBuilder();
            String line = "";
            int breaks = 0;
            for (String w : para.replace("-\n", "- ").replace("-~", "- ").replaceAll("[\n~]", " ").split(" +")) {
                if (line.isEmpty()) line = w;
                else if (width(line) + 1 + width(w) <= width && !line.endsWith("-")) line += " " + w;
                else if (line.endsWith("-") && width(line) + width(w) <= width) line += w;
                else {
                    b.append(line).append(breaks++ == 0 ? '\n' : '~');
                    line = w;
                }
            }
            out.add(b.append(line).toString());
        }
        return String.join("\f", out);
    }
}
