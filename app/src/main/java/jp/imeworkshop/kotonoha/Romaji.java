package jp.imeworkshop.kotonoha;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/** Common Japanese romanization spellings and small-kana input. */
final class Romaji {
    private static final Map<String, String> SYLLABLES = syllables();

    static boolean unfinished(char value) { return value >= 'a' && value <= 'z' || value == '\''; }

    static String reading(String typed, boolean resolveFinalN) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < typed.length();) {
            char current = typed.charAt(i);
            char next = i + 1 < typed.length() ? typed.charAt(i + 1) : 0;
            if (current == 'n') {
                if (next == 0) {
                    out.append(resolveFinalN ? 'ん' : 'n');
                    break;
                }
                if (next == '\'' || next == 'n') {
                    out.append('ん');
                    boolean nextSyllable = next == 'n' && i + 2 < typed.length()
                            && "aiueoy".indexOf(typed.charAt(i + 2)) >= 0;
                    i += nextSyllable ? 1 : 2;
                    continue;
                }
                if ("aiueoy".indexOf(next) < 0) {
                    out.append('ん');
                    i++;
                    continue;
                }
            }
            if ((current == next && "bcdfghjklmpqrstvwxyz".indexOf(current) >= 0)
                    || (current == 't' && typed.startsWith("ch", i + 1))) {
                out.append('っ');
                i++;
                continue;
            }
            int width = Math.min(4, typed.length() - i);
            String kana = null;
            while (width > 0 && kana == null) {
                kana = SYLLABLES.get(typed.substring(i, i + width));
                if (kana == null) width--;
            }
            if (kana != null) {
                out.append(kana);
                i += width;
            } else {
                out.append(current == '-' ? 'ー' : current);
                i++;
            }
        }
        return out.toString();
    }

    private static Map<String, String> syllables() {
        Map<String, String> rules = new HashMap<>();
        row(rules, "", "あいうえお");
        row(rules, "k", "かきくけこ");
        row(rules, "s", "さしすせそ");
        row(rules, "t", "たちつてと");
        row(rules, "n", "なにぬねの");
        row(rules, "h", "はひふへほ");
        row(rules, "m", "まみむめも");
        row(rules, "r", "らりるれろ");
        row(rules, "g", "がぎぐげご");
        row(rules, "z", "ざじずぜぞ");
        row(rules, "d", "だぢづでど");
        row(rules, "b", "ばびぶべぼ");
        row(rules, "p", "ぱぴぷぺぽ");
        row(rules, "v", "ゔぁ ゔぃ ゔ ゔぇ ゔぉ");
        row(rules, "f", "ふぁ ふぃ ふ ふぇ ふぉ");
        row(rules, "j", "じゃ じ じゅ じぇ じょ");
        for (String small : new String[]{"x", "l"}) {
            row(rules, small, "ぁぃぅぇぉ");
            rules.put(small + "tu", "っ");
            rules.put(small + "tsu", "っ");
            rules.put(small + "ya", "ゃ");
            rules.put(small + "yu", "ゅ");
            rules.put(small + "yo", "ょ");
            rules.put(small + "wa", "ゎ");
        }
        for (String[] pair : new String[][]{{"ky","き"}, {"gy","ぎ"}, {"sy","し"}, {"sh","し"},
                {"zy","じ"}, {"jy","じ"}, {"ty","ち"}, {"cy","ち"}, {"ch","ち"}, {"dy","ぢ"},
                {"ny","に"}, {"hy","ひ"}, {"by","び"}, {"py","ぴ"}, {"my","み"}, {"ry","り"}}) {
            rules.put(pair[0] + "a", pair[1] + "ゃ");
            rules.put(pair[0] + "u", pair[1] + "ゅ");
            rules.put(pair[0] + "o", pair[1] + "ょ");
            rules.put(pair[0] + "e", pair[1] + "ぇ");
        }
        String aliases = "shi=し chi=ち tsu=つ ya=や yu=ゆ yo=よ wa=わ wo=を wi=うぃ we=うぇ "
                + "ca=か ci=し cu=く ce=せ co=こ kwa=くぁ gwa=ぐぁ "
                + "thi=てぃ thu=てゅ dhi=でぃ dhu=でゅ twu=とぅ dwu=どぅ "
                + "tsa=つぁ tsi=つぃ tse=つぇ tso=つぉ";
        for (String alias : aliases.split(" ")) {
            String[] pair = alias.split("=");
            rules.put(pair[0], pair[1]);
        }
        return Collections.unmodifiableMap(rules);
    }

    private static void row(Map<String, String> rules, String initial, String kana) {
        String[] forms = kana.contains(" ") ? kana.split(" ") : null;
        for (int i = 0; i < 5; i++) {
            rules.put(initial + "aiueo".charAt(i), forms == null ? kana.substring(i, i + 1) : forms[i]);
        }
    }
}
