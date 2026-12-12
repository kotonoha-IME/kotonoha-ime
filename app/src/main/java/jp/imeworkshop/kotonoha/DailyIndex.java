package jp.imeworkshop.kotonoha;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

final class DailyIndex {
    record Word(String surface, String reading, int score) {}

    private final ByteBuffer table;
    private final int count, base;

    DailyIndex(byte[] bytes) throws IOException {
        this(ByteBuffer.wrap(bytes));
    }

    DailyIndex(ByteBuffer bytes) throws IOException {
        table = bytes.asReadOnlyBuffer();
        if (table.capacity() < 12 || table.getInt(0) != 0x4b445031) throw new IOException("Invalid prediction table");
        count = table.getInt(4);
        if (count < 1 || count > (table.capacity() - 12) / 4) throw new IOException("Invalid table size");
        base = 12 + 4 * count;
        if (table.getInt(8) != 0 || table.getInt(base - 4) != table.capacity() - base) throw new IOException("Invalid offsets");
    }

    List<Word> lookup(char type, String key) {
        byte[] tag = (type + key).getBytes(StandardCharsets.UTF_8);
        for (int lo = 0, hi = count - 1; lo <= hi;) {
            int mid = (lo + hi) >>> 1;
            int start = base + table.getInt(8 + 4 * mid), end = base + table.getInt(12 + 4 * mid);
            if (start < base || end > table.capacity() || end <= start) return Collections.emptyList();
            int tab = start;
            while (tab < end && table.get(tab) != '\t') tab++;
            int cmp = compare(tag, start, tab);
            if (cmp < 0) hi = mid - 1;
            else if (cmp > 0) lo = mid + 1;
            else if (tab == end) return Collections.emptyList();
            else {
                byte[] record = new byte[end - tab - 1];
                ByteBuffer view = table.duplicate();
                view.position(tab + 1);
                view.get(record);
                String[] fields = new String(record, StandardCharsets.UTF_8).split("\t");
                List<Word> words = new ArrayList<>();
                for (int i = 0; i + 2 < fields.length; i += 3) {
                    words.add(new Word(fields[i], fields[i + 1], Integer.parseInt(fields[i + 2])));
                }
                return words;
            }
        }
        return Collections.emptyList();
    }

    private int compare(byte[] key, int start, int end) {
        int shared = Math.min(key.length, end - start);
        for (int i = 0; i < shared; i++) {
            int diff = (key[i] & 255) - (table.get(start + i) & 255);
            if (diff != 0) return diff;
        }
        return key.length - (end - start);
    }
}
