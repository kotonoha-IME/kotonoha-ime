package jp.imeworkshop.kotonoha;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.Collections;
import java.util.List;

/** Immutable draft. All offsets address displayed UTF-16 text; saved readings have their own lengths.
 * The service installs a proposed state only after the editor accepts the corresponding text.
 */
final class CompositionState {
    record Converted(int start, int end, String reading) {}
    record Target(int start, int end, int limit, String reading, boolean converted) {
        boolean present() { return start < end && DailySuggestions.reading(reading); }
    }
    private final String text;
    private final List<Converted> converted;
    private final Target target;
    private final boolean focused;

    private CompositionState(String text, List<Converted> converted, Target target, boolean focused) {
        this.text = text;
        this.converted = Collections.unmodifiableList(new ArrayList<>(converted));
        this.target = target;
        this.focused = focused;
    }

    static CompositionState empty() { return raw(""); }
    static CompositionState raw(String text) {
        CompositionState state = new CompositionState(text, Collections.emptyList(), none(), false);
        return state.withTarget(state.firstTarget(), false);
    }
    String text() { return text; }
    Target target() { return target; }
    List<Converted> converted() { return converted; }
    boolean focused() { return focused; }
    private static Target none() { return none(0); }
    // A literal has a real position even though it has no convertible reading.
    private static Target none(int position) { return new Target(position, position, position, "", false); }
    /** An editing selection may cover literals or several saved readings without being convertible. */
    private CompositionState editingRange(int start, int end) {
        int a = Math.max(0, Math.min(start, text.length()));
        int b = Math.max(a, Math.min(end, text.length()));
        if (!boundary(text, a)) a--;
        if (!boundary(text, b)) b++;
        return withTarget(new Target(a, b, b, "", false), true);
    }
    private CompositionState withTarget(Target value, boolean focus) {
        return new CompositionState(text, converted, value, focus);
    }

    /** A normal edit invalidates only saved readings that it actually intersects. */
    CompositionState edit(int start, int end, String inserted, int caret) {
        if (!boundary(text, start) || !boundary(text, end) || end < start)
            throw new IllegalArgumentException("invalid draft edit");
        String value = text.substring(0, start) + inserted + text.substring(end);
        int delta = inserted.length() - (end - start);
        List<Converted> marks = new ArrayList<>();
        for (Converted mark : converted) {
            if (mark.end() <= start) marks.add(mark);
            else if (mark.start() >= end) marks.add(new Converted(mark.start() + delta, mark.end() + delta, mark.reading()));
        }
        // Appending a combining mark/variation selector can join the preceding surface even
        // though the edited interval did not overlap it. Its saved reading is no longer valid.
        marks.removeIf(mark -> !clusterEdge(value, mark.start()) || !clusterEdge(value, mark.end()));
        CompositionState next = new CompositionState(value, marks, none(), focused);
        boolean appending = !focused && start == text.length() && start == end;
        return next.withTarget(appending ? next.firstTarget() : next.runAt(Math.max(0, caret - 1)), focused);
    }

    CompositionState selectRange(int start, int end) {
        if (start > end) { int swap = start; start = end; end = swap; }
        if (!boundary(text, start) || !boundary(text, end) || start == end) return editingRange(start, end);
        for (Converted mark : converted) {
            if (mark.start() == start && mark.end() == end)
                return withTarget(new Target(start, end, end, mark.reading(), true), true);
        }
        String reading = text.substring(start, end);
        if (!DailySuggestions.reading(reading) || overlapsConverted(start, end)) return editingRange(start, end);
        for (int at = start; at < end; at++) if (!plainKanaAt(at)) return editingRange(start, end);
        int limit = end;
        while (limit < text.length() && limit - start < 64 && plainKanaAt(limit)
                && !overlapsConverted(limit, limit + 1)) limit++;
        return withTarget(new Target(start, end, limit, reading, false), true);
    }

    CompositionState focusAt(int offset, int[] wordBoundaries, boolean wholeRun) {
        if (text.isEmpty()) return this;
        int point = Math.max(0, Math.min(offset, text.length()));
        if (!boundary(text, point)) point--;
        Target run = runAt(point);
        if (!run.present()) return withTarget(none(point), true);
        if (run.converted() || wholeRun) return withTarget(run, true);
        int start = run.start(), end = run.end();
        for (int cut : wordBoundaries) {
            if (cut > start && cut <= point && cut < end) start = cut;
            if (cut > point && cut < end) { end = cut; break; }
        }
        return selectRange(start, end);
    }

    CompositionState navigate(boolean right, int[] boundaries) {
        List<Target> parts = parts(boundaries);
        if (parts.isEmpty()) return this;
        int exact = -1;
        for (int i = 0; i < parts.size(); i++) {
            Target part = parts.get(i);
            if (part.start() == target.start() && part.end() == target.end()) { exact = i; break; }
        }
        if (exact >= 0) return withTarget(parts.get(Math.max(0, Math.min(parts.size() - 1, exact + (right ? 1 : -1)))), true);
        Target run = target.present() && !target.converted() ? runAt(target.start()) : none(target.start());
        if (run.present() && target.start() == run.start() && target.end() == run.end()) {
            // Whole-run highlighting has no single current part. Enter from the
            // requested side instead of making both navigation buttons inert.
            if (right) {
                for (Target part : parts) if (part.start() >= target.start() && part.end() <= target.end())
                    return withTarget(part, true);
            } else {
                for (int i = parts.size() - 1; i >= 0; i--) {
                    Target part = parts.get(i);
                    if (part.start() >= target.start() && part.end() <= target.end()) return withTarget(part, true);
                }
            }
        }
        if (right) {
            for (Target part : parts) if (part.start() >= target.end()) return withTarget(part, true);
        } else {
            for (int i = parts.size() - 1; i >= 0; i--) if (parts.get(i).end() <= target.start()) return withTarget(parts.get(i), true);
        }
        return this;
    }

    CompositionState whole() {
        if (target.present()) return withTarget(runAt(target.start()), true);
        // Keep direction relative to the literal/caret; never jump back to offset zero.
        CompositionState next = navigate(true, new int[0]);
        return next == this ? navigate(false, new int[0]) : next;
    }

    CompositionState applied(String replacement, String reading) {
        if (!target.present() || replacement.isEmpty()) return this;
        int start = target.start(), end = target.end();
        CompositionState next = edit(start, end, replacement, start + replacement.length());
        List<Converted> marks = new ArrayList<>(next.converted);
        marks.add(new Converted(start, start + replacement.length(), reading));
        marks.sort(Comparator.comparingInt(Converted::start));
        return new CompositionState(next.text, marks,
                new Target(start, start + replacement.length(), start + replacement.length(), reading, true), true);
    }

    /** Earlier raw kana must stay editable when a middle segment is selected. */
    boolean canCommitThroughTarget() {
        for (int i = 0; i < target.start(); i++)
            if (plainKanaAt(i) && !overlapsConverted(i, i + 1)) return false;
        return true;
    }

    int commitEnd() {
        int end = target.end();
        while (end < text.length()) {
            Converted mark = convertedAt(end);
            if (mark != null && mark.start() == end) { end = mark.end(); continue; }
            if (plainKanaAt(end)) break;
            end += Character.charCount(text.codePointAt(end));
        }
        return end;
    }

    CompositionState tail(int start) {
        List<Converted> marks = new ArrayList<>();
        for (Converted mark : converted) if (mark.start() >= start)
            marks.add(new Converted(mark.start() - start, mark.end() - start, mark.reading()));
        CompositionState next = new CompositionState(text.substring(start), marks, none(), false);
        return next.withTarget(next.firstTarget(), false);
    }

    private List<Target> parts(int[] boundaries) {
        List<Target> result = new ArrayList<>();
        int i = 0;
        while (i < text.length()) {
            Target part = runAt(i);
            if (!part.present() || part.start() < i) { i++; continue; }
            if (part.converted()) result.add(part);
            else {
                int a = part.start();
                for (int cut : boundaries) if (cut > a && cut < part.end()) {
                    result.add(new Target(a, cut, part.end(), text.substring(a, cut), false)); a = cut;
                }
                result.add(new Target(a, part.end(), part.end(), text.substring(a, part.end()), false));
            }
            i = part.end();
        }
        return result;
    }

    private Target firstTarget() {
        for (int i = 0; i < text.length(); i++) {
            Target result = runAt(i);
            if (result.present()) return result;
        }
        return none();
    }

    private Target runAt(int offset) {
        if (offset < 0 || offset >= text.length()) return none(Math.max(0, Math.min(offset, text.length())));
        Converted mark = convertedAt(offset);
        if (mark != null) return new Target(mark.start(), mark.end(), mark.end(), mark.reading(), true);
        if (!plainKanaAt(offset)) return none(offset);
        int a = offset, b = offset + 1;
        while (a > 0 && plainKanaAt(a - 1) && !overlapsConverted(a - 1, a)) a--;
        // A very long run is split into engine-sized reading windows without dropping its suffix.
        a += ((offset - a) / 64) * 64;
        while (b < text.length() && b - a < 64 && plainKanaAt(b) && !overlapsConverted(b, b + 1)) b++;
        return new Target(a, b, b, text.substring(a, b), false);
    }

    /** Noncanonical kana clusters remain literal; never leave a combining suffix on a candidate.
     * Actual cursor/edit grapheme boundaries are provided by Android ICU in the service.
     */
    private boolean plainKanaAt(int at) {
        return at >= 0 && at < text.length() && ReadingSpan.kana(text.charAt(at))
                && clusterEdge(text, at) && clusterEdge(text, at + 1);
    }

    private static boolean clusterEdge(String value, int at) {
        if (!boundary(value, at)) return false;
        if (at == 0 || at == value.length()) return true;
        int next = value.codePointAt(at), previous = value.codePointBefore(at);
        return !continuation(next) && previous != 0x200D && !prepend(previous);
    }

    private static boolean continuation(int codePoint) {
        int type = Character.getType(codePoint);
        return type == Character.NON_SPACING_MARK || type == Character.COMBINING_SPACING_MARK
                || type == Character.ENCLOSING_MARK || codePoint == 0x200C || codePoint == 0x200D
                || codePoint >= 0x1F3FB && codePoint <= 0x1F3FF
                || codePoint >= 0xE0020 && codePoint <= 0xE007F;
    }

    // Conservatively keep format characters attached to their following kana literal. This
    // includes Unicode Prepend characters without maintaining an independent grapheme engine.
    private static boolean prepend(int codePoint) {
        return Character.getType(codePoint) == Character.FORMAT && codePoint != 0x200C;
    }

    private Converted convertedAt(int position) {
        for (Converted mark : converted) if (position >= mark.start() && position < mark.end()) return mark;
        return null;
    }
    private boolean overlapsConverted(int start, int end) {
        for (Converted mark : converted) if (start < mark.end() && end > mark.start()) return true;
        return false;
    }
    static boolean boundary(String text, int at) {
        return at >= 0 && at <= text.length() && (at == 0 || at == text.length()
                || !Character.isSurrogatePair(text.charAt(at - 1), text.charAt(at)));
    }
}
