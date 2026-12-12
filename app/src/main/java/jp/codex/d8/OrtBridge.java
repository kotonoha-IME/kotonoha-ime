package jp.codex.d8;

import ai.onnxruntime.*;
import java.nio.*;
import java.util.*;
import jp.imeworkshop.kotonoha.engine.ConversionEngine.Cancellation;

/** Each engine has one serialized worker. Only completed decoder tensors can become a bank. */
public final class OrtBridge implements AutoCloseable {
    private final OrtEnvironment env = OrtEnvironment.getEnvironment();
    private final Map<String, OrtSession> models = new HashMap<>();
    private final Map<String, OrtSession.Result> banks = new HashMap<>();
    private final Map<String, OrtSession.Result> pending = new HashMap<>();
    private Cancellation active;

    // Last tree() call non-overlapping nanosecond breakdown for Runtime diagnostics.
    private volatile long lastFeedNs, lastRunNs, lastOutCopyNs, lastJavaTreeNs;

    public void bind(Cancellation token) { active = token; }
    public void metric(String name, double amount) { PhoneTrace.measure(name, amount); }
    public void checkpoint() throws InterruptedException { if (active != null) active.check(); }

    public long[] lastTreeTimings() {
        return new long[] { lastFeedNs, lastRunNs, lastOutCopyNs, lastJavaTreeNs };
    }

    public void openModel(String path) throws Exception {
        openModelConfigured(path, 2, false, "");
    }

    public void openModelConfigured(String path, int intraThreads, boolean allowSpinning, String profilePrefix) throws Exception {
        if (models.containsKey(path)) return;
        try (OrtSession.SessionOptions opt = new OrtSession.SessionOptions()) {
            opt.setIntraOpNumThreads(Math.max(1, intraThreads));
            opt.setInterOpNumThreads(1);
            opt.addConfigEntry("session.intra_op.allow_spinning", allowSpinning ? "1" : "0");
            if (profilePrefix != null && !profilePrefix.isEmpty()) {
                opt.enableProfiling(profilePrefix);
            }
            models.put(path, env.createSession(path, opt));
        }
    }

    public String endProfiling(String path) throws Exception {
        OrtSession session = models.get(path);
        if (session == null) return "";
        return session.endProfiling();
    }

    private static ByteBuffer buffer(byte[] bytes) {
        return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
    }

    private static void discard(Map<String, OrtSession.Result> map, String path) {
        OrtSession.Result old = map.remove(path);
        if (old != null) old.close();
    }

    public void publish(String path) {
        discard(banks, path);
        OrtSession.Result result = pending.remove(path);
        if (result != null) banks.put(path, result);
    }

    public byte[] tree(String path, byte[] embedded, byte[] depth, byte[] mask, byte[] points,
                       byte[] indices, byte[] keep, boolean retain) throws Exception {
        long tEntry = System.nanoTime();
        checkpoint();
        int nodes = depth.length / Long.BYTES;
        int width = embedded.length / (Float.BYTES * nodes);
        int kept = keep.length / Long.BYTES;
        Map<String, OnnxTensor> owned = new HashMap<>();
        long start = PhoneTrace.tick();
        String tag = path.contains("d-ort-") ? "windows_d_ort" : "windows_q4_ort";
        OrtSession.Result output = null;
        discard(pending, path);
        long tBeforeRun = tEntry;
        long tAfterRun = tEntry;
        try {
            owned.put("embedded", OnnxTensor.createTensor(env, buffer(embedded).asFloatBuffer(), new long[]{nodes, width}));
            owned.put("depth", OnnxTensor.createTensor(env, buffer(depth).asLongBuffer(), new long[]{nodes}));
            owned.put("mask", OnnxTensor.createTensor(env, buffer(mask).asFloatBuffer(), new long[]{1, nodes, kept + nodes}));
            owned.put("points", OnnxTensor.createTensor(env, buffer(points).asLongBuffer(), new long[]{points.length / 8}));
            owned.put("indices", OnnxTensor.createTensor(env, buffer(indices).asLongBuffer(), new long[]{indices.length / 16, 2}));
            owned.put("keep", OnnxTensor.createTensor(env, buffer(keep).asLongBuffer(), new long[]{kept}));
            OrtSession session = models.get(path);
            OrtSession.Result old = banks.get(path);
            Map<String, OnnxTensor> feed = new HashMap<>(owned);
            if (old == null) {
                if (kept != 0) throw new IllegalStateException("Missing previous bank");
                owned.put("emptyBank", OnnxTensor.createTensor(env, FloatBuffer.allocate(width), new long[]{1, width}));
            }
            for (int i = 0; i < session.getNumOutputs() - 1; i++) {
                feed.put("past" + i, old == null ? owned.get("emptyBank") : (OnnxTensor) old.get("next" + i).get());
            }
            PhoneTrace.elapsed(tag + "_feed", start);
            tBeforeRun = System.nanoTime();
            long run = PhoneTrace.tick();
            try { output = CancelableOrt.run(session, feed, active); }
            finally {
                tAfterRun = System.nanoTime();
                PhoneTrace.elapsed(tag + "_run", run);
            }
            FloatBuffer v = ((OnnxTensor) output.get("values").get()).getFloatBuffer();
            byte[] result = new byte[v.remaining() * 4];
            buffer(result).asFloatBuffer().put(v);
            if (retain) { pending.put(path, output); output = null; }
            if (start != 0) {
                PhoneTrace.measure(tag + "_fresh_nodes", nodes);
                PhoneTrace.measure(tag + "_saved_nodes", kept);
            }
            return result;
        } finally {
            if (output != null) output.close();
            for (OnnxTensor t : owned.values()) t.close();
            long tExit = System.nanoTime();
            lastFeedNs = Math.max(0L, tBeforeRun - tEntry);
            lastRunNs = Math.max(0L, tAfterRun - tBeforeRun);
            lastOutCopyNs = Math.max(0L, tExit - tAfterRun);
            lastJavaTreeNs = Math.max(0L, tExit - tEntry);
            PhoneTrace.elapsed(tag, start);
        }
    }

    public void close() throws OrtException {
        for (OrtSession.Result v : pending.values()) v.close();
        for (OrtSession.Result v : banks.values()) v.close();
        pending.clear();
        banks.clear();
        for (OrtSession s : models.values()) s.close();
        models.clear();
        active = null;
    }
}
