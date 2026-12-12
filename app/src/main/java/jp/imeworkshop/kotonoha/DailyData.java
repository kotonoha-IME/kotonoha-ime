package jp.imeworkshop.kotonoha;

import android.content.Context;
import android.content.SharedPreferences;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import jp.imeworkshop.kotonoha.DailySuggestions.Entry;
import jp.imeworkshop.kotonoha.DailySuggestions.Learned;

final class DailyData {
    record Clip(String text, boolean pinned, long seenAt) {}

    private static final long CLIP_TTL = 60 * 60 * 1000L;
    private static final int CLIP_LIMIT = 20;
    private final SharedPreferences store;
    private String dictionaryRaw, learnedRaw;
    private List<Entry> dictionary = Collections.emptyList();
    private List<Learned> learned = Collections.emptyList();

    DailyData(Context context) {
        store = context.getSharedPreferences("daily_input_local", Context.MODE_PRIVATE);
    }

    synchronized List<Entry> dictionary() {
        String raw = store.getString("dictionary", "[]");
        if (!raw.equals(dictionaryRaw)) {
            List<Entry> items = new ArrayList<>();
            for (JSONArray row : rows(raw)) items.add(new Entry(row.optString(0), row.optString(1)));
            dictionary = Collections.unmodifiableList(items);
            dictionaryRaw = raw;
        }
        return dictionary;
    }

    synchronized boolean saveEntry(Entry previous, String reading, String surface) {
        reading = DailySuggestions.normalizeReading(reading);
        surface = surface.trim();
        if (!DailySuggestions.reading(reading) || surface.isEmpty() || surface.length() > 64
                || surface.chars().anyMatch(Character::isISOControl)) return false;
        Entry item = new Entry(reading, surface);
        List<Entry> items = new ArrayList<>(dictionary());
        items.remove(previous);
        if (!items.contains(item)) {
            if (items.size() >= 500) return false;
            items.add(item);
        }
        writeDictionary(items);
        return true;
    }

    synchronized void deleteEntry(Entry item) {
        List<Entry> items = new ArrayList<>(dictionary());
        items.remove(item);
        writeDictionary(items);
    }

    private void writeDictionary(List<Entry> items) {
        JSONArray value = new JSONArray();
        for (Entry entry : items) value.put(new JSONArray().put(entry.reading()).put(entry.surface()));
        store.edit().putString("dictionary", value.toString()).apply();
    }

    synchronized List<Learned> history() {
        String raw = store.getString("learning", "[]");
        if (!raw.equals(learnedRaw)) {
            List<Learned> items = new ArrayList<>();
            for (JSONArray row : rows(raw)) {
                items.add(new Learned(row.optString(0), row.optString(1), row.optString(2), row.optInt(3)));
            }
            learned = Collections.unmodifiableList(items);
            learnedRaw = raw;
        }
        return learned;
    }

    synchronized void learn(String reading, String surface, String context) {
        if (!DailySuggestions.reading(reading) || surface.isEmpty() || surface.length() > 64) return;
        List<Learned> items = new ArrayList<>(history());
        int count = 1;
        for (int i = 0; i < items.size(); i++) {
            Learned entry = items.get(i);
            if (entry.reading().equals(reading) && entry.surface().equals(surface) && entry.context().equals(context)) {
                count = Math.min(99, items.remove(i).count() + 1);
                break;
            }
        }
        items.add(0, new Learned(reading, surface, context, count));
        if (items.size() > 220) items.remove(items.size() - 1);
        writeHistory(items);
    }

    synchronized void deleteHistory(Learned entry) {
        List<Learned> items = new ArrayList<>(history());
        items.remove(entry);
        writeHistory(items);
    }

    private void writeHistory(List<Learned> items) {
        JSONArray value = new JSONArray();
        for (Learned entry : items) {
            value.put(new JSONArray().put(entry.reading()).put(entry.surface()).put(entry.context()).put(entry.count()));
        }
        store.edit().putString("learning", value.toString()).apply();
    }

    void clearHistory() {
        store.edit().remove("learning").apply();
    }

    static String contextKey(String text) {
        String context = DailySuggestions.left(text);
        if (context.isEmpty()) return "";
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(context.getBytes(StandardCharsets.UTF_8));
            return java.util.Base64.getEncoder().encodeToString(digest);
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    List<Clip> clips() {
        List<Clip> result = new ArrayList<>();
        long now = System.currentTimeMillis();
        List<JSONArray> saved = rows(store.getString("clipboard", "[]"));
        for (JSONArray row : saved) {
            Clip clip = new Clip(row.optString(0), row.optBoolean(1), row.optLong(2));
            if (!clip.text().isEmpty() && (clip.pinned() || now - clip.seenAt() < CLIP_TTL)) result.add(clip);
        }
        if (result.size() < saved.size()) writeClips(result);
        return result;
    }

    void captureClip(String text, long timestamp) {
        if (text.isEmpty() || text.length() > 2048) return;
        if (timestamp > 0) {
            if (timestamp == store.getLong("clipboard_observed", 0)) return;
            store.edit().putLong("clipboard_observed", timestamp).apply();
        }
        List<Clip> result = clips();
        for (Clip clip : result) if (clip.text().equals(text)) return;
        if (result.size() == CLIP_LIMIT) {
            int drop = result.size() - 1;
            while (drop >= 0 && result.get(drop).pinned()) drop--;
            if (drop < 0) return;
            result.remove(drop);
        }
        result.add(0, new Clip(text, false, System.currentTimeMillis()));
        writeClips(result);
    }

    void editClip(Clip clip, boolean delete) {
        List<Clip> result = clips();
        int index = result.indexOf(clip);
        if (index < 0) return;
        if (delete) result.remove(index);
        else result.set(index, new Clip(clip.text(), !clip.pinned(), System.currentTimeMillis()));
        writeClips(result);
    }

    void clearClips() {
        store.edit().remove("clipboard").apply();
    }

    List<String> recents() {
        List<String> items = new ArrayList<>();
        for (JSONArray row : rows(store.getString("palette", "[]"))) items.add(row.optString(0));
        return items;
    }

    void rememberPalette(String value) {
        List<String> items = recents();
        items.remove(value);
        items.add(0, value);
        if (items.size() > 24) items.remove(items.size() - 1);
        JSONArray data = new JSONArray();
        for (String item : items) data.put(new JSONArray().put(item));
        store.edit().putString("palette", data.toString()).apply();
    }

    void clearPalette() {
        store.edit().remove("palette").apply();
    }

    private void writeClips(List<Clip> items) {
        JSONArray value = new JSONArray();
        for (Clip item : items) {
            value.put(new JSONArray().put(item.text()).put(item.pinned()).put(item.seenAt()));
        }
        store.edit().putString("clipboard", value.toString()).apply();
    }

    private static List<JSONArray> rows(String raw) {
        List<JSONArray> result = new ArrayList<>();
        try {
            JSONArray data = new JSONArray(raw);
            for (int i = 0; i < data.length(); i++) {
                JSONArray row = data.optJSONArray(i);
                if (row != null) result.add(row);
            }
        } catch (JSONException ignored) {
            // A malformed preference is treated as empty.
        }
        return result;
    }
}
