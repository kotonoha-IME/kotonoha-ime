package jp.imeworkshop.kotonoha;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import jp.imeworkshop.kotonoha.engine.ConversionEngine.Candidate;
import jp.imeworkshop.kotonoha.engine.ConversionEngine.Request;
import jp.imeworkshop.kotonoha.engine.ConversionEngine.Segment;

/** Projects dictionary path boundaries into optional app operations, without reranking a model.
 * The path is evidence of reading/surface alignment, not a grammatical bunsetsu annotation.
 */
final class PartialCandidates {
    record Prefix(String surface, String reading, int consumed) {}

    static List<Segment> path(Request request, Candidate candidate) {
        if (candidate.span() == null || candidate.span().start() != 0
                || candidate.span().end() != request.reading().length()
                || candidate.segments() == null || candidate.segments().isEmpty()) return Collections.emptyList();
        int at = 0;
        StringBuilder surface = new StringBuilder();
        for (Segment part : candidate.segments()) {
            if (part == null || part.start() != at || part.end() <= at
                    || !CompositionState.boundary(request.reading(), part.end())
                    || part.surface() == null || part.surface().isEmpty()) return Collections.emptyList();
            at = part.end();
            surface.append(part.surface());
        }
        if (at != request.reading().length() || !surface.toString().equals(candidate.replacement()))
            return Collections.emptyList();
        return candidate.segments();
    }

    static Prefix first(Request request, Candidate candidate) {
        List<Segment> parts = path(request, candidate);
        if (parts.size() < 2) return null;
        int last = groupEnd(request.reading(), parts, 0);
        int end = parts.get(last).end();
        if (end >= request.reading().length()) return null;
        StringBuilder surface = new StringBuilder();
        boolean changed = false;
        for (int i = 0; i <= last; i++) {
            Segment part = parts.get(i);
            surface.append(part.surface());
            changed |= !literal(request.reading(), part);
        }
        // Do not fill the strip with clipped raw readings from a dictionary fallback.
        return changed ? new Prefix(surface.toString(), request.reading().substring(0, end), end) : null;
    }

    static int[] boundaries(Request request, Candidate candidate) {
        List<Segment> parts = path(request, candidate);
        if (parts.size() < 2 || parts.stream().allMatch(p -> literal(request.reading(), p))) return new int[0];
        List<Integer> cuts = new ArrayList<>();
        cuts.add(0);
        for (int i = 0; i < parts.size();) {
            int last = groupEnd(request.reading(), parts, i);
            cuts.add(parts.get(last).end());
            i = last + 1;
        }
        return cuts.stream().mapToInt(Integer::intValue).toArray();
    }

    private static int groupEnd(String reading, List<Segment> parts, int first) {
        int last = first;
        int leading = 0;
        // A remaining particle before a converted word travels with that word.
        while (last + 1 < parts.size() && shortLiteral(reading, parts.get(last))
                && leading + parts.get(last).end() - parts.get(last).start() <= 2) {
            leading += parts.get(last).end() - parts.get(last).start();
            last++;
        }
        int suffix = 0;
        while (last + 1 < parts.size() && shortLiteral(reading, parts.get(last + 1))) {
            Segment next = parts.get(last + 1);
            int width = next.end() - next.start();
            if (suffix + width > 4) break;
            suffix += width;
            last++;
        }
        return last;
    }

    private static boolean literal(String reading, Segment part) {
        return reading.substring(part.start(), part.end()).equals(part.surface());
    }

    private static boolean shortLiteral(String reading, Segment part) {
        int width = part.end() - part.start();
        return width <= 2 && literal(reading, part) && DailySuggestions.reading(part.surface());
    }

    private PartialCandidates() {}
}
