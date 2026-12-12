package jp.imeworkshop.kotonoha.engine;

import java.util.Collections;
import java.util.List;

final class DirectEngine implements ConversionEngine {
    @Override public Capabilities capabilities() { return new Capabilities(false, false, false); }
    @Override public List<Candidate> convert(Request request, Cancellation cancellation) {
        return Collections.emptyList();
    }
}
