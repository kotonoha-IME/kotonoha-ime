package jp.imeworkshop.kotonoha;

/** First convertible run, with literal characters kept in the draft in their original order. */
record ReadingSpan(int start, int end, int limit) {
    static ReadingSpan first(String draft, int requestedEnd) {
        int start = 0;
        while (start < draft.length() && !kana(draft.charAt(start))) start++;
        int limit = start;
        while (limit < draft.length() && limit - start < 64 && kana(draft.charAt(limit))) limit++;
        int end = requestedEnd > start ? Math.min(requestedEnd, limit) : limit;
        return new ReadingSpan(start, end, limit);
    }

    static boolean kana(char c) {
        return c >= 'ぁ' && c <= 'ゖ' || c == 'ー';
    }

    boolean present() { return start < end; }
    String reading(String draft) { return draft.substring(start, end); }

    // Keep punctuation following this run with the confirmed part, up to the next kana.
    int confirmedEnd(String draft) {
        int offset = end;
        if (end == limit) {
            while (offset < draft.length() && !kana(draft.charAt(offset))) offset++;
        }
        return offset;
    }
}
