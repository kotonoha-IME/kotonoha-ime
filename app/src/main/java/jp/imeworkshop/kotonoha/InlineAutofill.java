package jp.imeworkshop.kotonoha;

import android.annotation.SuppressLint;
import android.annotation.TargetApi;
import android.content.Context;
import android.os.Bundle;
import android.util.Size;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InlineSuggestion;
import android.view.inputmethod.InlineSuggestionsRequest;
import android.view.inputmethod.InlineSuggestionsResponse;
import android.widget.inline.InlinePresentationSpec;
import androidx.autofill.inline.UiVersions;
import androidx.autofill.inline.common.TextViewStyle;
import androidx.autofill.inline.common.ViewStyle;
import androidx.autofill.inline.v1.InlineSuggestionUi;
import java.util.List;

/** Docks opaque framework-owned autofill views in the IME. All state belongs to the main thread. */
@TargetApi(30)
final class InlineAutofill {
    private static final int LIMIT = 4;
    private final Context ime;
    private final InlineSuggestionBatch<View> batch = new InlineSuggestionBatch<>();
    private KeyboardView host;
    private boolean eligible, requested;

    InlineAutofill(Context ime) {
        this.ime = ime;
    }

    void editorChanged(boolean enabled) {
        eligible = enabled;
        requested = false;
        batch.begin(0);
        publish();
    }

    void showIn(KeyboardView view) {
        if (host != null && host != view) host.showInlineAutofill(List.of());
        host = view;
        publish();
    }

    @SuppressLint("RestrictedApi") // AndroidX's documented v1 style builders.
    InlineSuggestionsRequest request(Bundle uiExtras) {
        if (!eligible || !UiVersions.getVersions(uiExtras).contains(UiVersions.INLINE_UI_VERSION_1)) return null;
        batch.begin(0);
        publish();
        int height = dp(42);
        int width = Math.max(1, ime.getResources().getDisplayMetrics().widthPixels - dp(20));
        ViewStyle chip = new ViewStyle.Builder().setBackgroundColor(0xfff7faf7)
                .setPadding(dp(7), 0, dp(7), 0).build();
        Bundle style = UiVersions.newStylesBuilder().addStyle(InlineSuggestionUi.newStyleBuilder()
                .setChipStyle(chip).setSingleIconChipStyle(chip)
                .setTitleStyle(new TextViewStyle.Builder().setTextSize(15f).setTextColor(0xff18342e).build())
                .setSubtitleStyle(new TextViewStyle.Builder().setTextSize(12f).setTextColor(0xff35584f).build())
                .build()).build();
        InlinePresentationSpec spec = new InlinePresentationSpec.Builder(
                new Size(Math.min(width, dp(48)), height), new Size(Math.min(width, dp(248)), height))
                .setStyle(style).build();
        requested = true;
        return new InlineSuggestionsRequest.Builder(List.of(spec)).setMaxSuggestionCount(LIMIT).build();
    }

    boolean respond(InlineSuggestionsResponse response) {
        if (!eligible || !requested) return false;
        List<InlineSuggestion> suggestions = response.getInlineSuggestions();
        int count = Math.min(suggestions.size(), LIMIT);
        Object token = batch.begin(count);
        publish();
        Size wrap = new Size(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        for (int pos = 0; pos < count; pos++) {
            final int index = pos;
            try {
                suggestions.get(pos).inflate(ime, wrap, ime.getMainExecutor(), view -> {
                    if (batch.receive(token, index, view)) publish();
                });
            } catch (RuntimeException error) {
                if (batch.receive(token, index, null)) publish();
            }
        }
        return true;
    }

    private void publish() {
        if (host != null) host.showInlineAutofill(batch.readyViews());
    }

    private int dp(int size) {
        return Math.round(ime.getResources().getDisplayMetrics().density * size);
    }
}
