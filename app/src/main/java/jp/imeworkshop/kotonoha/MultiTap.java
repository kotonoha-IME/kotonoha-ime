package jp.imeworkshop.kotonoha;

/** Key actions advance the sequence. No delayed editor edits are posted. */
final class MultiTap {
    private static final long TIMEOUT_MS = 850;
    private String group = "";
    private int index;
    private long last;

    record Step(String text, boolean replace) {}

    Step tap(String group, long now, boolean canReplace) {
        boolean replace = canReplace && this.group.equals(group) && now - last < TIMEOUT_MS;
        index = replace ? (index + 1) % group.length() : 0;
        this.group = group;
        last = now;
        return new Step(group.substring(index, index + 1), replace);
    }

    void clear() { group = ""; }
}
