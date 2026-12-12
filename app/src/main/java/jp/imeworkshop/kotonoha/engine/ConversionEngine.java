package jp.imeworkshop.kotonoha.engine;

import java.util.List;
import java.util.ArrayList;
import java.util.Collections;

/** Synchronous engine API. Every lifecycle call runs on one worker, off the Android UI thread. */
public interface ConversionEngine extends AutoCloseable {
    enum Mode { KANA, LATIN, NUMBER }
    enum Kind { CONVERT, PREDICT, RECONVERT }
    record Capabilities(boolean prediction, boolean reconversion, boolean leftContext) {}
    record RequestId(long editorSession, long revision) {}

    /** Half-open UTF-16 offset range relative to the request's immutable composing text. */
    record Span(int start, int end) {
        public boolean fits(String text) {
            return start >= 0 && end >= start && end <= text.length()
                    && boundary(text, start) && boundary(text, end);
        }

        private static boolean boundary(String text, int offset) {
            return offset == 0 || offset == text.length()
                    || !Character.isSurrogatePair(text.charAt(offset - 1), text.charAt(offset));
        }
    }

    record Request(RequestId id, String reading, String leftContext, Mode mode, Kind kind, Span span) {}
    /** One dictionary-path edge. Offsets use UTF-16 in the complete Request.reading,
     * never offsets in the converted surface. Metadata is optional, not a score. */
    record Segment(int start, int end, String surface) {}

    record Candidate(String id, String label, String replacement, int rank, Span span,
                     List<Segment> segments) {
        public Candidate {
            segments = segments == null ? Collections.emptyList() : Collections.unmodifiableList(new ArrayList<>(segments));
        }
        public Candidate(String id, String label, String replacement, int rank, Span span) {
            this(id, label, replacement, rank, span, Collections.emptyList());
        }
    }

    interface Cancellation {
        boolean cancelled();
        default AutoCloseable onCancel(Runnable action) { return () -> {}; }
        default void check() throws InterruptedException {
            if (cancelled() || Thread.currentThread().isInterrupted()) throw new InterruptedException();
        }
    }

    Capabilities capabilities();
    default void initialize(Cancellation cancellation) throws Exception { cancellation.check(); }
    List<Candidate> convert(Request request, Cancellation cancellation) throws Exception;
    @Override default void close() throws Exception {}
}
