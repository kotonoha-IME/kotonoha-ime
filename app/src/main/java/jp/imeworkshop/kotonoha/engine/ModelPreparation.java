package jp.imeworkshop.kotonoha.engine;

import android.content.Context;
import org.json.JSONException;
import org.json.JSONObject;

/** Warm only the verified, on-disk model pack while the user sets up the keyboard. */
public final class ModelPreparation {
    private enum Status { NOT_STARTED, RUNNING, READY, FAILED }
    private static Status status = Status.NOT_STARTED;
    private static long startedNs;
    private static long endedNs;

    private ModelPreparation() {}

    public static synchronized String settingsStatus() {
        return switch (status) {
            case NOT_STARTED -> "変換モデルは未準備です";
            case RUNNING -> "変換モデルを準備中…";
            case READY -> "変換モデルの準備完了";
            case FAILED -> "変換モデルを読み込めませんでした";
        };
    }

    public static synchronized boolean failed() {
        return status == Status.FAILED;
    }

    public static synchronized String keyboardStatus(boolean typing) {
        if (status == Status.RUNNING || (typing && status != Status.READY)) return "モデル準備・変換中…";
        if (status == Status.FAILED) return "モデル読込失敗";
        return status == Status.NOT_STARTED ? "モデルは初回入力時に準備" : "";
    }

    public static synchronized void onModelSelected(Context context) {
        if (status == Status.RUNNING || status == Status.READY) return;
        Context app = context.getApplicationContext();
        startedNs = System.nanoTime();
        endedNs = 0;
        status = Status.RUNNING;
        new Thread(() -> {
            boolean success = false;
            try {
                ResearchBackendFactory.prewarm(app);
                success = true;
            } catch (Exception ignored) {
                // First input can retry using the same installer, including after a partial write.
            } finally {
                synchronized (ModelPreparation.class) {
                    endedNs = System.nanoTime();
                    status = success ? Status.READY : Status.FAILED;
                }
            }
        }, "ime-model-preparation").start();
    }

    public static synchronized JSONObject snapshot() throws JSONException {
        JSONObject out = new JSONObject().put("status", status.name()).put("failure_stage", ResearchBackendFactory.failureStage);
        if (status != Status.NOT_STARTED) {
            long now = System.nanoTime();
            out.put("elapsed_ms", ((endedNs == 0 ? now : endedNs) - startedNs) / 1e6);
            if (endedNs != 0) out.put("finished_ms_ago", (now - endedNs) / 1e6);
        }
        return out;
    }
}
