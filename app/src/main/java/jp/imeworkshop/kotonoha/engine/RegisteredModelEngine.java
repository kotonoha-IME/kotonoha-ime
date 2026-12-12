package jp.imeworkshop.kotonoha.engine;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Collections;
import java.util.Map;

/** Converts the registered D8＋自作24.20M 4bit result contract to IME candidates. */
public final class RegisteredModelEngine implements ConversionEngine {
    public static final String MODEL = "Kotonoha 24M-B E1_opt";

    /** Backend metadata uses UTF-16 offsets relative to the backend's reading slice.
     * Unknown/malformed metadata is ignored; it never filters or reorders normal words. */
    public record Ranking(String display, List<String> dictionary, List<String> menu, Boolean q4Called,
                          Map<String, List<Segment>> segments) {
        public Ranking(String display, List<String> dictionary, List<String> menu, Boolean q4Called) {
            this(display, dictionary, menu, q4Called, Collections.emptyMap());
        }
        public Ranking(String display, List<String> dictionary, List<String> menu) {
            this(display, dictionary, menu, null, Collections.emptyMap());
        }
    }
    public record Trace(RequestId id,Boolean called){}
    private volatile Trace lastTrace;
    public Boolean called(RequestId id){
        Trace t=lastTrace;
        return t!=null && t.id().equals(id)?t.called():null;
    }

    /** A complete local backend owns dictionary generation, tokenization, scoring, and display choice. */
    public interface Backend extends AutoCloseable {
        default boolean leftContext() { return true; }
        void open(Cancellation cancellation) throws Exception;
        Ranking rank(String ctx, String reading, Cancellation cancellation) throws Exception;
        @Override void close() throws Exception;
    }

    private final Backend backend;
    public RegisteredModelEngine(Backend backend) { this.backend = backend; }

    @Override public Capabilities capabilities() { return new Capabilities(false, false, backend.leftContext()); }

    @Override public void initialize(Cancellation cancellation) throws Exception {
        cancellation.check();
        backend.open(cancellation);
    }

    @Override public List<Candidate> convert(Request request, Cancellation cancellation) throws Exception {
        cancellation.check();
        if (request.mode() != Mode.KANA || request.kind() != Kind.CONVERT
                || !request.span().fits(request.reading())) throw new IllegalArgumentException("request");
        String y = request.reading().substring(request.span().start(), request.span().end());
        String ctx = tail(request.leftContext(), 64);
        Ranking ranking = backend.rank(ctx, y, cancellation);
        cancellation.check();
        if (ranking.display() == null || ranking.display().isEmpty()
                || !ranking.dictionary().contains(ranking.display())) {
            throw new IllegalStateException("research result");
        }
        LinkedHashSet<String> order = new LinkedHashSet<>();
        order.add(ranking.display());
        order.addAll(ranking.menu() == null ? ranking.dictionary() : ranking.menu());
        order.addAll(ranking.dictionary());
        List<Candidate> candidates = new ArrayList<>(order.size());
        for (String text : order) {
            if (text == null || text.isEmpty() || !ranking.dictionary().contains(text)) continue;
            int rank = candidates.size();
            candidates.add(new Candidate("registered-" + rank, text, text, rank, request.span(),
                    validatedSegments(ranking.segments(), y, text, request.span().start())));
        }
        lastTrace=new Trace(request.id(),ranking.q4Called());
        return candidates;
    }

    /** Require an exact, contiguous, complete path before exposing any partial boundary. */
    private static List<Segment> validatedSegments(Map<String, List<Segment>> metadata,
                                                    String reading, String surface, int offset) {
        if (metadata == null) return Collections.emptyList();
        List<Segment> path = metadata.get(surface);
        if (path == null || path.isEmpty() || path.size() > reading.codePointCount(0, reading.length())) {
            return Collections.emptyList();
        }
        int next = 0;
        StringBuilder joined = new StringBuilder();
        List<Segment> result = new ArrayList<>(path.size());
        for (Segment part : path) {
            if (part == null || part.start() != next || part.end() <= part.start()
                    || part.surface() == null || part.surface().isEmpty()
                    || !new Span(part.start(), part.end()).fits(reading)) return Collections.emptyList();
            joined.append(part.surface());
            // A path which cannot reproduce the normal candidate is not trustworthy metadata.
            if (!surface.startsWith(joined.toString())) return Collections.emptyList();
            result.add(new Segment(offset + part.start(), offset + part.end(), part.surface()));
            next = part.end();
        }
        return next == reading.length() && surface.contentEquals(joined) ? Collections.unmodifiableList(result) : Collections.emptyList();
    }

    private static String tail(String text, int points) {
        if (text == null) return "";
        int n = text.codePointCount(0, text.length());
        return text.substring(text.offsetByCodePoints(0, Math.max(0, n - points)));
    }

    @Override public void close() throws Exception { backend.close(); }
}
