package jp.imeworkshop.kotonoha.engine;

import android.content.Context;

/** Entry point for the pinned research-model backend. */
final class ResearchAdapter {
    static ConversionEngine create(Context context) {
        return new RegisteredModelEngine(ResearchBackendFactory.create(context));
    }

    private ResearchAdapter() {}
}
