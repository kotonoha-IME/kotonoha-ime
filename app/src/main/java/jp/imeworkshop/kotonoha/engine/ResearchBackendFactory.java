package jp.imeworkshop.kotonoha.engine;

import android.content.Context;
import com.chaquo.python.PyObject;
import com.chaquo.python.Python;
import com.chaquo.python.android.AndroidPlatform;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Collections;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;
import jp.codex.d8.OrtBridge;
import jp.codex.d8.PhoneTrace;
import jp.imeworkshop.kotonoha.engine.ConversionEngine.Cancellation;
import jp.imeworkshop.kotonoha.engine.ConversionEngine.Segment;

final class ResearchBackendFactory {
    static boolean available() { return true; }
    static volatile String failureStage = "";
    private static void recordFailure(String stage, Throwable error) {
        // File and line only. Interpreter error messages may contain editor input.
        String location = "";
        for (StackTraceElement f : error.getStackTrace()) {
            String name = f.getFileName();
            if (name!=null && name.matches("[A-Za-z0-9_]+\\.py")) {
                location = "/" + name + "/" + f.getLineNumber();
                break;
            }
        }
        failureStage=stage+"/"+error.getClass().getSimpleName()+location;
    }

    private static final class Runtime implements AutoCloseable {
        final OrtBridge bridge = new OrtBridge();
        final PyObject engine;
        Runtime(Context app) throws Exception {
            Path pack = PackInstaller.ensure(app);
            if (!Python.isStarted()) Python.start(new AndroidPlatform(app.getApplicationContext()));
            try {
                engine = Python.getInstance().getModule("mobile_entry")
                    .callAttr("LiveEngine", pack.toString(), bridge);
            } catch (RuntimeException | Error ex) {
                recordFailure("prepare", ex);
                bridge.close();
                throw ex;
            }
        }
        synchronized RegisteredModelEngine.Ranking convert(String ctx,String y,Cancellation cancel) throws Exception {
            cancel.check();
            bridge.bind(cancel);
            try {
                PhoneTrace.point("rank_begin");
                JSONObject row = new JSONObject(engine.callAttr("convert",ctx,y,false,PhoneTrace.tick()!=0).toString());
                cancel.check();
                JSONArray list=row.getJSONArray("words");
                ArrayList<String> words=new ArrayList<>(list.length());
                for(int i=0;i<list.length();i++) words.add(list.getString(i));
                PhoneTrace.point("rank_done");
                return new RegisteredModelEngine.Ranking(words.get(row.getInt("choice")),words,words,
                        row.getBoolean("called"), readSegments(row.optJSONObject("segments"), words, y));
            } catch(RuntimeException ex) {
                // A cancelled Java ORT call is returned through CPython as a Python exception.
                cancel.check();
                recordFailure("convert", ex);
                throw ex;
            } finally { bridge.bind(null); }
        }
        public synchronized void close() throws Exception {
            try { engine.callAttr("close"); } finally {
                try { engine.close(); } finally { bridge.close(); }
            }
        }
    }
    /** Parse optional transport data defensively; the ordinary ranking remains usable on failure. */
    private static Map<String, List<Segment>> readSegments(JSONObject object, List<String> words, String reading) {
        if (object == null) return Collections.emptyMap();
        Map<String, List<Segment>> result = new LinkedHashMap<>();
        for (String word : words) {
            JSONArray path = object.optJSONArray(word);
            if (path == null || path.length() == 0 || path.length() > reading.length()) continue;
            List<Segment> parts = new ArrayList<>(path.length());
            boolean valid = true;
            for (int i = 0; i < path.length(); i++) {
                JSONArray edge = path.optJSONArray(i);
                if (edge == null || edge.length() != 3 || !(edge.opt(0) instanceof Integer)
                        || !(edge.opt(1) instanceof Integer) || !(edge.opt(2) instanceof String)) {
                    valid = false;
                    break;
                }
                parts.add(new Segment(edge.optInt(0), edge.optInt(1), edge.optString(2)));
            }
            if (valid) result.put(word, Collections.unmodifiableList(parts));
        }
        return Collections.unmodifiableMap(result);
    }

    private static Runtime ready;
    private static int users;
    static synchronized void prewarm(Context app) throws Exception {
        if (ready==null) ready=new Runtime(app);
    }
    private static synchronized Runtime acquire(Context app) throws Exception {
        prewarm(app);
        users++;
        return ready;
    }
    private static synchronized void release() throws Exception {
        if (--users==0) {
            Runtime old=ready;
            ready=null;
            old.close();
        }
    }
    static RegisteredModelEngine.Backend create(Context app) {
        return new RegisteredModelEngine.Backend() {
            private Runtime runtime;
            public void open(Cancellation cancel) throws Exception {
                cancel.check();
                if(runtime==null) runtime=acquire(app);
            }
            public RegisteredModelEngine.Ranking rank(String ctx,String y,Cancellation cancel) throws Exception {
                return runtime.convert(ctx,y,cancel);
            }
            public void close() throws Exception {
                if(runtime!=null) {runtime=null; release();}
            }
        };
    }
    private ResearchBackendFactory() {}
}
