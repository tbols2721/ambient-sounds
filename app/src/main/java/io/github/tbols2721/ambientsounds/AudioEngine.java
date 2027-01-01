package io.github.tbols2721.ambientsounds;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.os.Process;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/** Only the blocking writer owns AudioTrack. Recording IO/decoder and rail warmup run off that thread. */
final class AudioEngine {
    static final AudioAttributes ATTRIBUTES = new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build();
    interface Completion {
        void started(AudioEngine engine, long selection);
        void switchFailed(AudioEngine engine, Ambience.Sound stillPlaying, long selection);
        void finished(AudioEngine engine, boolean error);
    }
    static final class Config {
        final Ambience.Sound sound; final double volume, bass;
        Config(Ambience.Sound sound, double volume, double bass) { this.sound = sound; this.volume = volume; this.bass = bass; }
    }
    private static final class Desired {
        final Config config; final long selection;
        Desired(Config config, long selection) { this.config = config; this.selection = selection; }
    }
    private final AtomicReference<Desired> desired;
    private final Completion complete;
    private final Context context;
    private volatile boolean running = true, fading;
    private volatile AudioTrack track;
    AudioEngine(Context context, Config initial, Completion complete) {
        this.context = context.getApplicationContext();
        desired = new AtomicReference<>(new Desired(initial, 0));
        this.complete = complete;
    }
    void start() { new Thread(this::run, "ambient-audio").start(); }
    boolean configure(Config c) {
        Desired previous = desired.get();
        boolean changed = previous.config.sound != c.sound;
        desired.set(new Desired(c, previous.selection + (changed ? 1 : 0)));
        return changed;
    }
    boolean isCurrentSelection(long selection) { return desired.get().selection == selection; }
    void fade() { fading = true; }
    void stopNow() {
        running = false;
        AudioTrack current = track;
        if (current != null) try { current.pause(); } catch (IllegalStateException ignored) {}
    }

    private Ambience.Source firstSource(SourcePreparation loader) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while (running && !fading) {
            Desired next = desired.get();
            loader.request(next.config.sound, next.selection);
            SourcePreparation.Result prepared = loader.take(next.config.sound, next.selection);
            if (prepared != null && isCurrentSelection(prepared.selection)) {
                if (prepared.failed) throw new IllegalStateException("sound unavailable");
                return prepared.source;
            }
            if (System.nanoTime() - deadline >= 0) throw new IllegalStateException("sound preparation timeout");
            Thread.sleep(10);
        }
        return null;
    }

    private void run() {
        boolean error = false;
        AudioTrack local = null;
        SourcePreparation loader = null;
        try {
            RecordingCache cache = new RecordingCache(context);
            loader = new SourcePreparation((sound, cancelled) -> {
                if (sound.recorded()) return cache.open(sound, cancelled);
                Ambience.Source source = Ambience.procedural(sound, System.nanoTime());
                if (source instanceof RailSource) ((RailSource) source).warm(cancelled);
                return source;
            }, cache::clear);
            Ambience.Source source = firstSource(loader);
            if (source == null || !running || fading) return;
            Ambience dsp = new Ambience(source);
            Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO);
            int min = AudioTrack.getMinBufferSize(Ambience.SAMPLE_RATE, AudioFormat.CHANNEL_OUT_STEREO,
                    AudioFormat.ENCODING_PCM_16BIT);
            if (min <= 0) throw new IllegalStateException("audio buffer unavailable");
            int buffer = Math.max(min * 2, Ambience.SAMPLE_RATE * 4 / 5);
            local = new AudioTrack.Builder().setAudioAttributes(ATTRIBUTES)
                    .setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(Ambience.SAMPLE_RATE).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
                    .setTransferMode(AudioTrack.MODE_STREAM).setBufferSizeInBytes(buffer).build();
            if (local.getState() != AudioTrack.STATE_INITIALIZED) throw new IllegalStateException("audio not initialized");
            track = local;
            if (!running || fading) return;
            Desired latest = desired.get();
            dsp.configure(latest.config.volume, latest.config.bass);
            short[] chunk = new short[1920]; // 20 ms stereo, 960 sample frames
            dsp.render(chunk);
            int first = local.write(chunk, 0, chunk.length, AudioTrack.WRITE_BLOCKING);
            if (first != chunk.length) throw new IllegalStateException("audio prefill failed");
            if (!running || fading) return;
            local.play();
            long notified = -1, failed = -1, pending = -1, pendingDeadline = 0;
            boolean fadeStarted = false;
            while (running) {
                if (fading && !fadeStarted) { loader.cancel(); dsp.fadeOut(); fadeStarted = true; }
                latest = desired.get();
                if (!fadeStarted) {
                    dsp.configure(latest.config.volume, latest.config.bass);
                    if (!dsp.transitioning()) {
                        if (dsp.sound() == latest.config.sound) {
                            loader.cancel(); pending = -1;
                            if (notified != latest.selection) {
                                notified = latest.selection; complete.started(this, latest.selection);
                            }
                        } else if (failed != latest.selection) {
                            if (pending != latest.selection) {
                                pending = latest.selection;
                                pendingDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
                            }
                            loader.request(latest.config.sound, latest.selection);
                            SourcePreparation.Result prepared = loader.take(latest.config.sound, latest.selection);
                            if (isCurrentSelection(latest.selection) && (prepared != null
                                    || System.nanoTime() - pendingDeadline >= 0)) {
                                pending = -1;
                                if (prepared == null || prepared.failed) {
                                    failed = latest.selection;
                                    loader.cancel();
                                    complete.switchFailed(this, dsp.sound(), latest.selection);
                                } else {
                                    dsp.switchTo(prepared.source);
                                }
                            }
                        }
                    }
                }
                dsp.render(chunk);
                int wrote = 0;
                while (running && wrote < chunk.length) {
                    int n = local.write(chunk, wrote, chunk.length - wrote, AudioTrack.WRITE_BLOCKING);
                    if (n <= 0 || (n & 1) != 0) throw new IllegalStateException("audio output interrupted");
                    wrote += n;
                }
                if (fadeStarted && dsp.silent()) break;
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            error = running && !fading;
        } catch (RuntimeException ex) { error = running && !fading; }
        finally {
            if (loader != null) loader.close();
            track = null;
            try {
                if (local != null) {
                    try { local.pause(); local.flush(); } catch (IllegalStateException ignored) {}
                    local.release();
                }
            } finally { complete.finished(this, error); }
        }
    }
}
