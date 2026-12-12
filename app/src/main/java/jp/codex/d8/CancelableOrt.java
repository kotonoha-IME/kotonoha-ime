package jp.codex.d8;

import ai.onnxruntime.OnnxTensorLike;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;
import java.util.Map;
import jp.imeworkshop.kotonoha.engine.ConversionEngine.Cancellation;

/** Terminates only the ORT run owned by a superseded conversion request. */
final class CancelableOrt {
    private CancelableOrt() {}

    static OrtSession.Result run(OrtSession session, Map<String, ? extends OnnxTensorLike> feed,
                                 Cancellation cancellation) throws Exception {
        if (cancellation == null) return session.run(feed);
        cancellation.check();
        try (OrtSession.RunOptions options = new OrtSession.RunOptions();
             AutoCloseable registration = cancellation.onCancel(() -> terminate(options))) {
            cancellation.check();
            OrtSession.Result result;
            try {
                result = session.run(feed, options);
            } catch (OrtException ex) {
                cancellation.check();
                throw ex;
            }
            try {
                cancellation.check();
                return result;
            } catch (InterruptedException ex) {
                result.close();
                throw ex;
            }
        } catch (InterruptedException ex) {
            PhoneTrace.point("ort_run_cancelled");
            throw ex;
        }
    }

    private static void terminate(OrtSession.RunOptions options) {
        try {
            options.setTerminate(true);
        } catch (OrtException ignored) {
            // The worker also discards a completed result after its request is cancelled.
        }
    }
}
