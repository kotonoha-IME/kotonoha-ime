package jp.imeworkshop.kotonoha.engine;

import jp.codex.d8.PhoneTrace;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import jp.imeworkshop.kotonoha.engine.ConversionEngine.*;

/** All callers are on the main thread. Engine state belongs exclusively to the worker. */
public final class EngineWorker {
    public enum Error { INITIALIZATION, CONVERSION, TIMED_OUT }
    public interface Callback { void complete(Request request, List<Candidate> candidates, Error error); }
    public interface Dispatcher {
        void post(Runnable task);
        void schedule(Runnable task, long delayMs);
        void remove(Runnable task);
    }

    private final Dispatcher main;
    private final long coldTimeoutMs;
    private final long warmTimeoutMs;
    private final ThreadPoolExecutor executor = new ThreadPoolExecutor(1, 1, 0L,
            TimeUnit.MILLISECONDS, new LinkedBlockingQueue<>(), r -> new Thread(r, "ime-engine"));
    private Job active;
    private volatile ConversionEngine engine;
    private volatile boolean initialized;
    private volatile boolean initializationFailed;

    public EngineWorker(Dispatcher main, long coldTimeoutMs, long warmTimeoutMs) {
        this.main = main;
        this.coldTimeoutMs = coldTimeoutMs;
        this.warmTimeoutMs = warmTimeoutMs;
    }

    private static final class Job implements Cancellation {
        final AtomicBoolean stopped = new AtomicBoolean();
        Future<?> future;
        Runnable timeout;
        private Runnable abort;

        @Override public synchronized AutoCloseable onCancel(Runnable action) {
            if (stopped.get()) {
                action.run();
                return () -> {};
            }
            if (abort != null) throw new IllegalStateException("conversion already has an active run");
            abort = action;
            return () -> clearAbort(action);
        }

        private synchronized void clearAbort(Runnable action) {
            if (abort == action) abort = null;
        }

        synchronized void stop() {
            stopped.set(true);
            if (abort != null) abort.run();
        }
        @Override public boolean cancelled() { return stopped.get(); }
    }

    public void submit(ConversionEngine selected, Request request, Callback callback) {
        cancel();
        Job job = new Job();
        PhoneTrace.Token token=PhoneTrace.token(request.id().editorSession(),request.id().revision());
        PhoneTrace.event(token,"submit");
        active = job;
        job.timeout = () -> {
            if (active == job) {
                cancel();
                callback.complete(request, null, Error.TIMED_OUT);
            }
        };
        main.schedule(job.timeout, engine == selected && initialized
                ? warmTimeoutMs : coldTimeoutMs);
        job.future = executor.submit(() -> {
            PhoneTrace.bind(token);
            PhoneTrace.event(token,"worker_enter");
            try {
            Error error = null;
            List<Candidate> items = null;
            try {
                job.check();
                if (engine != selected) {
                    closeEngine();
                    engine = selected;
                }
                if (initializationFailed) {
                    error = Error.INITIALIZATION;
                } else {
                    if (!initialized) {
                        try {
                            engine.initialize(job);
                            initialized = true;
                        } catch (InterruptedException e) {
                            throw e;
                        } catch (Exception | LinkageError e) {
                            if (job.cancelled()) return;
                            initializationFailed = true;
                            error = Error.INITIALIZATION;
                        }
                    }
                    job.check();
                    if (error == null) items = new ArrayList<>(engine.convert(request, job));
                }
            } catch (InterruptedException e) {
                if (job.cancelled()) return;
                error = initialized ? Error.CONVERSION : Error.INITIALIZATION;
            } catch (Exception | LinkageError e) {
                error = Error.CONVERSION;
            }
            PhoneTrace.event(token,"worker_result");
            Error resultError = error;
            List<Candidate> resultItems = items;
            main.post(() -> {
                if (active != job) return;
                main.remove(job.timeout);
                active = null;
                PhoneTrace.event(token,"ui_callback_enter");
                callback.complete(request, resultItems, resultError);
            });
            } finally { PhoneTrace.event(token,"worker_exit"); PhoneTrace.unbind(); }
        });
    }

    /** Closes the loaded engine when switching away, even if the next field never requests conversion. */
    public void release() {
        cancel();
        executor.execute(this::closeEngine);
    }

    public void cancel() {
        if (active == null) return;
        active.stop();
        main.remove(active.timeout);
        active.future.cancel(true);
        executor.purge();
        active = null;
    }

    public void shutdown() {
        release();
        executor.shutdown();
    }

    private void closeEngine() {
        if (engine != null) {
            try {
                engine.close();
            } catch (Exception | LinkageError ignored) {
                // Do not expose exception data that may contain editor text.
            }
        }
        engine = null;
        initialized = false;
        initializationFailed = false;
    }
}
