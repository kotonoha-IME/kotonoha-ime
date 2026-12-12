package jp.imeworkshop.kotonoha;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Orders asynchronous UI results and rejects callbacks from superseded responses. */
final class InlineSuggestionBatch<T> {
    private List<T> slots = Collections.emptyList();
    private Object current = new Object();
    private int pending;
    private boolean[] delivered = new boolean[0];

    Object begin(int count) {
        current = new Object();
        slots = new ArrayList<>(Collections.nCopies(count, null));
        delivered = new boolean[count];
        pending = count;
        return current;
    }

    boolean receive(Object token, int index, T result) {
        if (token != current || delivered[index]) return false;
        delivered[index] = true;
        slots.set(index, result);
        return --pending == 0;
    }

    List<T> readyViews() {
        if (pending > 0) return Collections.emptyList();
        List<T> visible = new ArrayList<>();
        for (T view : slots) if (view != null) visible.add(view);
        return visible;
    }
}
