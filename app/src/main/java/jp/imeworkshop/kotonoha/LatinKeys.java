package jp.imeworkshop.kotonoha;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

final class LatinKeys {
    private static final List<String> LETTERS = Collections.unmodifiableList(Arrays.asList("qwertyuiop", "asdfghjkl", "zxcvbnm"));
    private static final List<String> SYMBOLS = Collections.unmodifiableList(Arrays.asList("1234567890", "@#$%&-+()=", "!*\"':;/?_~"));
    private static final List<String> MORE_SYMBOLS = Collections.unmodifiableList(Arrays.asList("1234567890", "[]{}<>\\|^`", "@.,!?:%&+#"));

    static List<String> rows(boolean symbols, boolean moreSymbols, boolean upper) {
        if (symbols) return moreSymbols ? MORE_SYMBOLS : SYMBOLS;
        if (!upper) return LETTERS;
        return LETTERS.stream().map(row -> row.toUpperCase(Locale.ROOT)).collect(Collectors.toList());
    }

    private LatinKeys() {}
}
