package jp.imeworkshop.kotonoha;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.text.Normalizer;
import jp.imeworkshop.kotonoha.DailyIndex.Word;

final class DailySuggestions {
    enum Kind { CONVERSION, PARTIAL, RAW, DICTIONARY, LEARNED, COMPLETION }
    record Entry(String reading, String surface) {}
    record Learned(String reading, String surface, String context, int count) {}
    /** consumed is a request-reading length, never a displayed-surface length. Zero means all. */
    record Choice(Kind kind, String surface, String reading, int score, int consumed) {
        Choice(Kind kind, String surface, String reading, int score) { this(kind, surface, reading, score, 0); }
    }

    private static String menuKey(Choice item) {
        // Equal surfaces with different consumed readings are different editing
        // operations. Keep the full conversion as well as the labelled prefix.
        return item.kind() == Kind.PARTIAL ? "\u0000partial:" + item.consumed() + ":"
                + item.reading() + ":" + item.surface() : item.surface();
    }

    static String normalizeReading(String value) {
        String text = Normalizer.normalize(value.trim(), Normalizer.Form.NFKC);
        StringBuilder normalized = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            normalized.append(c >= 'ァ' && c <= 'ヶ' ? (char) (c - 96) : c);
        }
        return normalized.toString();
    }

    static boolean reading(String value) {
        return !value.isEmpty() && value.length() <= 64 && value.chars().allMatch(c -> c >= 'ぁ' && c <= 'ゖ' || c == 'ー');
    }

    static String left(String text) {
        // Keep punctuation in the lookup key. Removing a closing quote/period could
        // invent a continuation that the table only observed before that separator.
        int start = text.offsetByCodePoints(text.length(), -Math.min(12, text.codePointCount(0, text.length())));
        for (int i = text.length() - 1; i >= start; i--) {
            char c = text.charAt(i);
            if (Character.isWhitespace(c) || Character.isSpaceChar(c)) {
                start = i + 1;
                break;
            }
        }
        return text.substring(start).replace('，', '、').replace(',', '、');
    }

    private static boolean lexicalContext(String text) {
        return text.codePoints().anyMatch(Character::isLetterOrDigit);
    }

    private static boolean contextBoundary(String text, int offset) {
        return offset <= 0 || offset >= text.length()
                || !Character.isSurrogatePair(text.charAt(offset - 1), text.charAt(offset));
    }

    static List<Choice> predict(DailyIndex index, String prefix, String left, String context,
                                List<Entry> dictionary, List<Learned> history) {
        if (prefix.length() > 16 || !reading(prefix)) return Collections.emptyList();
        Map<String, Word> related = new HashMap<>();
        if (index != null) {
            for (int length = left.length(); length >= 2; length--) {
                if (!contextBoundary(left, left.length() - length)) continue;
                String suffix = left.substring(left.length() - length);
                int points = suffix.codePointCount(0, suffix.length());
                if (points < 2 || !lexicalContext(suffix)) continue;
                List<Word> options = index.lookup('c', suffix);
                for (Word word : options) {
                    Word option = new Word(word.surface(), word.reading(), word.score() + 55 * points);
                    related.merge(word.surface(), option, (a, b) -> a.score() >= b.score() ? a : b);
                }
            }
        }
        List<Choice> ranked = new ArrayList<>();
        if (index != null && prefix.length() <= 12) {
            for (Word word : index.lookup('p', prefix)) {
                Word relation = related.get(word.surface());
                int bonus = relation == null ? 0 : Math.min(280, relation.score() / 4);
                ranked.add(new Choice(Kind.COMPLETION, word.surface(), word.reading(), word.score() + bonus));
            }
        }
        // Strong local collocations can be offered even when their prefix missed the global cutoff.
        for (Word word : related.values()) {
            if (word.reading().startsWith(prefix) && word.reading().length() > prefix.length()) {
                ranked.add(new Choice(Kind.COMPLETION, word.surface(), word.reading(), word.score() - 80));
            }
        }
        for (Entry entry : dictionary) {
            if (entry.reading().startsWith(prefix) && entry.reading().length() > prefix.length()) {
                ranked.add(new Choice(Kind.DICTIONARY, entry.surface(), entry.reading(), 2200));
            }
        }
        for (Learned item : history) {
            if (item.reading().startsWith(prefix) && item.reading().length() > prefix.length()) {
                ranked.add(new Choice(Kind.COMPLETION, item.surface(), item.reading(),
                        1050 + Math.min(20, item.count()) * 24 + (context.equals(item.context()) ? 200 : 0)));
            }
        }
        ranked.sort(Comparator.comparingInt(Choice::score).reversed().thenComparing(Choice::reading).thenComparing(Choice::surface));
        Set<String> surfaces = new HashSet<>(), readings = new HashSet<>();
        List<Choice> result = new ArrayList<>();
        appendRanked(ranked, result, surfaces, readings);
        return result;
    }

    private static void appendRanked(List<Choice> ranked, List<Choice> result, Set<String> surfaces, Set<String> readings) {
        for (Choice option : ranked) {
            if (result.size() == 4) break;
            if (surfaces.contains(option.surface()) || readings.contains(option.reading())) continue;
            if (option.kind() != Kind.DICTIONARY && result.stream().anyMatch(prior -> clippedVariant(prior, option))) continue;
            surfaces.add(option.surface());
            readings.add(option.reading());
            result.add(option);
        }
    }

    private static boolean clippedVariant(Choice a, Choice b) {
        Choice shorter = a.reading().length() <= b.reading().length() ? a : b;
        Choice longer = shorter == a ? b : a;
        return shorter.reading().length() >= 3
                && longer.reading().length() == shorter.reading().length() + 1
                && longer.reading().startsWith(shorter.reading()) && longer.surface().startsWith(shorter.surface());
    }

    static List<Choice> menu(String reading, List<Choice> normal, List<Choice> predictions,
                             List<Entry> dictionary, List<Learned> history, String context) {
        Map<String, Choice> used = new LinkedHashMap<>();
        for (Entry item : dictionary) {
            if (item.reading().equals(reading) && used.size() < 4) {
                used.putIfAbsent(item.surface(), new Choice(Kind.DICTIONARY, item.surface(), reading, 0));
            }
        }
        List<Choice> ordinary = new ArrayList<>(normal);
        if (!history.isEmpty()) {
            Map<String, Integer> boost = new HashMap<>();
            for (Learned item : history) {
                if (item.reading().equals(reading)) boost.merge(item.surface(),
                        item.count() + (item.context().equals(context) ? 3 : 0), Math::max);
            }
            Set<String> available = new HashSet<>(used.keySet());
            for (Choice candidate : ordinary) available.add(candidate.surface());
            boost.entrySet().stream().filter(item -> !available.contains(item.getKey()) && !item.getKey().equals(reading))
                    .sorted(Map.Entry.<String, Integer>comparingByValue().reversed().thenComparing(Map.Entry::getKey))
                    .limit(2)
                    .forEach(item -> ordinary.add(new Choice(Kind.LEARNED, item.getKey(), reading, item.getValue())));
            ordinary.sort(Comparator.comparingInt((Choice item) -> boost.getOrDefault(item.surface(), 0)).reversed());
        }
        // Keep the first two fixed conversions ahead of predictions, then mix in one completion
        // before every three remaining conversions. Deduplication favors any exact conversion.
        Set<String> exact = new HashSet<>();
        for (Choice item : ordinary) if (item.kind() != Kind.PARTIAL) exact.add(item.surface());
        exact.add(reading);
        List<Choice> extra = new ArrayList<>();
        for (Choice item : predictions) if (!exact.contains(item.surface())) extra.add(item);
        int p = 0;
        for (int i = 0; i < ordinary.size(); i++) {
            if (i >= 2 && (i - 2) % 3 == 0 && p < extra.size()) {
                Choice item = extra.get(p++);
                used.putIfAbsent(menuKey(item), item);
            }
            Choice item = ordinary.get(i);
            used.putIfAbsent(menuKey(item), item);
        }
        for (; p < extra.size(); p++) {
            Choice item = extra.get(p);
            used.putIfAbsent(menuKey(item), item);
        }
        if (!reading.isEmpty()) used.putIfAbsent(reading, new Choice(Kind.RAW, reading, reading, 0));
        return new ArrayList<>(used.values());
    }
}
