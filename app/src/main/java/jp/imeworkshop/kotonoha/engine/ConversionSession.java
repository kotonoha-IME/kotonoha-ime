package jp.imeworkshop.kotonoha.engine;

import jp.imeworkshop.kotonoha.engine.ConversionEngine.*;

/** Ported from Sumire CandidateRefreshCoordinator. Copyright (c) 2024 Kazuma Naka. MIT. */
public final class ConversionSession {
    private long sessionId;
    private long revision;
    private Request current;

    public void restart() {
        sessionId++;
        revision = 0;
        current = null;
    }

    public void invalidate() {
        revision++;
        current = null;
    }

    public Request publish(String reading, String left, Mode mode) {
        current = new Request(new RequestId(sessionId, ++revision), reading, left, mode,
                Kind.CONVERT, new Span(0, reading.length()));
        return current;
    }

    public boolean isCurrent(Request request) {
        return current == request;
    }

    public Request current() {
        return current;
    }

    /** A candidate may replace a subrange of the composition, never surrounding editor text. */
    public String apply(Request request, Candidate candidate, String snapshot) {
        if (!isCurrent(request) || !request.reading().equals(snapshot) || candidate == null
                || candidate.span() == null || candidate.replacement() == null
                || !candidate.span().fits(snapshot) || candidate.span().start() == candidate.span().end()
                || candidate.span().start() < request.span().start()
                || candidate.span().end() > request.span().end()) return null;
        Span span = candidate.span();
        return snapshot.substring(0, span.start()) + candidate.replacement()
                + snapshot.substring(span.end());
    }
}
