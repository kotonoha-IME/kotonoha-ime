package jp.imeworkshop.kotonoha;

/**
 * Adapted from Sumire TenKey, KeyMap, KeyInfo, FlickGestureMath and CharExtension.
 * Copyright (c) 2024 Kazuma Naka. MIT.
 */
final class SumireKeys {
    static final int TAP = 0, LEFT = 1, UP = 2, RIGHT = 3, DOWN = 4;
    // Same center matrix and left/top/right/bottom order as the Sumire ten-key view.
    static final String[] KANA = {
            "あいうえお", "かきくけこ", "さしすせそ",
            "たちつてと", "なにぬねの", "はひふへほ",
            "まみむめも", "や（ゆ）よ", "らりるれろ",
            "", "わをんー〜", "、。？！…"
    };
    static final String[] LATIN = {
            "@#&_1", "abc\u00002", "def\u00003",
            "ghi\u00004", "jkl\u00005", "mno\u00006",
            "pqrs7", "tuv\u00008", "wxyz9",
            "", "'.-+0", ",!?/:"
    };
    static final String[] NUMBER = {
            "1", "2", "3",
            "4", "5", "6",
            "7", "8", "9",
            "*", "0-+=", ".,/#%"
    };

    static String tapGroup(String row, boolean kana, boolean upper) {
        if (kana && row.equals(KANA[7])) return "やゆよ";
        if (kana && row.equals(KANA[10])) return "わをんー〜";
        if (kana) return row;
        String group = row.replace("\u0000", "");
        return upper ? group.toUpperCase(java.util.Locale.ROOT) : group;
    }
    private static final String[] VARIANTS = {
            "あぁ", "いぃ", "うぅゔ", "えぇ", "おぉ",
            "かが", "きぎ", "くぐ", "けげ", "こご", "さざ", "しじ", "すず", "せぜ", "そぞ",
            "ただ", "ちぢ", "つっづ", "てで", "とど", "はばぱ", "ひびぴ", "ふぶぷ",
            "へべぺ", "ほぼぽ", "やゃ", "ゆゅ", "よょ", "わゎ"
    };

    static float threshold(int sensitivity, int touchSlop) {
        int clamped = Math.max(1, Math.min(200, sensitivity));
        float multiplier = clamped <= 100
                ? 1.5f + (3.5f - 1.5f) * ((clamped - 1) / 99f)
                : 3.5f + (4.25f - 3.5f) * ((clamped - 100) / 100f);
        return touchSlop * multiplier;
    }

    static int direction(float dx, float dy, float threshold) {
        float safe = Math.max(threshold, 1f);
        if (dx * dx + dy * dy < safe * safe) return TAP;
        if (Math.abs(dx) > Math.abs(dy)) return dx < 0 ? LEFT : RIGHT;
        return dy < 0 ? UP : DOWN;
    }

    static String value(String values, int direction, boolean uppercase) {
        if (values.length() <= direction || values.charAt(direction) == 0) return "";
        char c = values.charAt(direction);
        return String.valueOf(uppercase ? Character.toUpperCase(c) : c);
    }

    static char nextVariant(char input) {
        for (String row : VARIANTS) {
            int offset = row.indexOf(input);
            if (offset >= 0) return row.charAt((offset + 1) % row.length());
        }
        return input;
    }

    private SumireKeys() {}
}
