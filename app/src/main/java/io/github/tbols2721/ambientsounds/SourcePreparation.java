package io.github.tbols2721.ambientsounds;

import java.io.IOException;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.FutureTask;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

/** Latest request wins, one bounded process-wide preparation worker, no audio-thread codec/file IO. */
final class SourcePreparation {
    interface Factory { Ambience.Source prepare(Ambience.Sound sound, BooleanSupplier cancelled) throws IOException; }
    private static final ThreadPoolExecutor WORKER = new ThreadPoolExecutor(1, 1, 5, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(1), r -> {
                Thread thread = new Thread(r, "ambient-preparation"); thread.setDaemon(true); return thread;
            });
    static { WORKER.allowCoreThreadTimeOut(true); }

    private static final class Request {
        final Ambience.Sound sound;
        final long selection;
        Request(Ambience.Sound sound, long selection) { this.sound = sound; this.selection = selection; }
    }
    static final class Result {
        final long selection;
        final Ambience.Source source;
        final boolean failed;
        Result(long selection, Ambience.Source source, boolean failed) {
            this.selection = selection; this.source = source; this.failed = failed;
        }
    }

    private final Factory factory;
    private final Runnable cleanup;
    private final FutureTask<Void> task;
    private volatile Request wanted;
    private volatile boolean closed;
    private Result ready;

    SourcePreparation(Factory factory, Runnable cleanup) {
        this.factory = factory; this.cleanup = cleanup;
        task = new FutureTask<>(() -> { run(); return null; });
        WORKER.execute(task); // if an older native prepare has stalled, bounded queue rejection is explicit
    }

    synchronized void request(Ambience.Sound sound, long selection) {
        if (closed) return;
        if (wanted != null && wanted.selection == selection && wanted.sound == sound) return;
        wanted = new Request(sound, selection); ready = null; notifyAll();
    }
    synchronized Result take(Ambience.Sound sound, long selection) {
        if (wanted == null || wanted.sound != sound || wanted.selection != selection || ready == null) return null;
        Result result = ready; ready = null; return result;
    }
    synchronized void cancel() { if (wanted != null || ready != null) { wanted = null; ready = null; notifyAll(); } }
    synchronized void close() {
        closed = true; cancel(); task.cancel(true); WORKER.remove(task);
    }

    private void run() {
        Request processed = null;
        try {
            while (!closed) {
                Request request;
                synchronized (this) {
                    while (!closed && (wanted == null || wanted == processed)) wait();
                    if (closed) return;
                    request = wanted;
                }
                processed = request;
                BooleanSupplier cancelled = () -> closed || wanted != request || Thread.currentThread().isInterrupted();
                Ambience.Source source = null;
                boolean failed = false;
                try { source = factory.prepare(request.sound, cancelled); }
                catch (IOException | RuntimeException e) { failed = true; }
                if (source == null || source.sound() != request.sound) { source = null; failed = true; }
                synchronized (this) {
                    if (!closed && wanted == request && !cancelled.getAsBoolean())
                        ready = new Result(request.selection, source, failed);
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally { cleanup.run(); }
    }
}
