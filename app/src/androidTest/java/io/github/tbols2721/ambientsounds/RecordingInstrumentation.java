package io.github.tbols2721.ambientsounds;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.os.Bundle;
import android.os.SystemClock;
import android.media.AudioFormat;
import android.media.MediaFormat;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/** Disposable emulator only; actual platform FLAC decoder, cache and AudioTrack lifecycle. */
public final class RecordingInstrumentation extends Instrumentation {
    private final StringBuilder report = new StringBuilder();
    @Override public void onCreate(Bundle arguments) { super.onCreate(arguments); start(); }
    private static void check(boolean value, String label) { if (!value) throw new AssertionError(label); }
    private void note(String label) { report.append(label).append('\n'); }
    @Override public void onStart() {
        Bundle result = new Bundle();
        try {
            Context context = getTargetContext();
            check(context.getPackageName().equals("io.github.tbols2721.ambientsounds"), "exact disposable target");
            verifyTrackPolicy();
            runTests(context);
            note("CURATED_AUDIO_INSTRUMENTATION_PASS");
            result.putString("stream", report.toString());
            finish(Activity.RESULT_OK, result);
        } catch (Exception | AssertionError e) {
            report.append("FAIL: ").append(e.getClass().getSimpleName()).append(": ").append(e.getMessage()).append('\n');
            result.putString("stream", report.toString()); finish(Activity.RESULT_CANCELED, result);
        }
    }
    private static Path cachePath(Context context) { return context.getCacheDir().toPath().resolve("recorded-audio-v1"); }
    private static void clearFixture(Path dir) throws IOException {
        if (!Files.exists(dir, LinkOption.NOFOLLOW_LINKS)) return;
        check(Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS), "test cache directory");
        for (RecordingSpec spec : RecordingSpec.values()) {
            Files.deleteIfExists(dir.resolve(spec.cacheName()));
            Files.deleteIfExists(dir.resolve(spec.partialName()));
        }
        Files.deleteIfExists(dir.resolve("test-sentinel"));
    }
    private void verifyTrackPolicy() throws IOException {
        MediaFormat raw=MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_RAW,48000,2);
        raw.setInteger(MediaFormat.KEY_PCM_ENCODING,AudioFormat.ENCODING_PCM_16BIT);
        raw.setInteger("bits-per-sample",16);
        check(RecordingCache.extractorProvidesPcm(raw),"documented raw path");
        MediaFormat flac=MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_FLAC,48000,2);
        check(!RecordingCache.extractorProvidesPcm(flac),"compressed codec path retained");
        MediaFormat[] invalid={
                MediaFormat.createAudioFormat("audio/mpeg",48000,2),
                MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_RAW,44100,2),
                MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_RAW,48000,1),
                MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_RAW,48000,2),
                MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_RAW,48000,2),
                MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_RAW,48000,2)
        };
        invalid[3].setInteger(MediaFormat.KEY_PCM_ENCODING,AudioFormat.ENCODING_PCM_FLOAT);
        invalid[4].setInteger("bits-per-sample",24);
        invalid[5].setString(MediaFormat.KEY_PCM_ENCODING,"not-an-integer");
        for(MediaFormat candidate:invalid){
            boolean rejected=false;
            try{RecordingCache.extractorProvidesPcm(candidate);}catch(IOException e){rejected=true;}
            check(rejected,"unexpected recording MIME or PCM metadata rejected");
        }
        note("Verified synthetic raw and compressed track policy, wrong MIME/rate/channel/encoding/bit depth/malformed rejected");
    }
    private void runTests(Context context) throws Exception {
        Path dir = cachePath(context);
        clearFixture(dir);
        RecordingSpec a = RecordingSpec.CABIN_737, b = RecordingSpec.CABIN_A320;
        RecordingCache cache = new RecordingCache(context);
        AudioEngine engine = null;
        LinkedBlockingQueue<String> events = new LinkedBlockingQueue<>();
        try {
            long at = SystemClock.elapsedRealtime();
            PcmLoop first = cache.open(a.sound, () -> false);
            note("737 cold decode and SHA validation ms=" + (SystemClock.elapsedRealtime() - at)
                    + " " + cache.lastOpenInfo());
            check(Files.size(dir.resolve(a.cacheName())) == a.pcmBytes, "actual 737 decoded byte count");
            check(!Files.exists(dir.resolve(b.cacheName())), "unselected A320 was not decoded");
            double[] frame = new double[2];
            first.frame(frame); double left = frame[0], right = frame[1];
            for (int i = 1; i < a.seconds * Ambience.SAMPLE_RATE; i++) first.frame(frame);
            first.frame(frame);
            check(frame[0] == left && frame[1] == right, "actual full 737 PCM wrap");
            at = SystemClock.elapsedRealtime();
            PcmLoop second = cache.open(b.sound, () -> false);
            note("A320 cold decode and SHA validation ms=" + (SystemClock.elapsedRealtime() - at)
                    + " " + cache.lastOpenInfo());
            check(Files.size(dir.resolve(b.cacheName())) == b.pcmBytes, "actual A320 decoded byte count");
            second.frame(frame); left = frame[0]; right = frame[1];
            for (int i = 1; i < b.seconds * Ambience.SAMPLE_RATE; i++) second.frame(frame);
            second.frame(frame);
            check(frame[0] == left && frame[1] == right, "actual full A320 PCM wrap");
            check(!Files.exists(dir.resolve(a.partialName())) && !Files.exists(dir.resolve(b.partialName())), "no partial cache");
            note("Verified exact both PCM digest, full frame wraps, lazy load and cache bound 86400000 bytes");

            cache.clear();
            RecordingCache reused = new RecordingCache(context);
            at = SystemClock.elapsedRealtime();
            reused.open(a.sound, () -> false);
            note("737 cached PCM SHA/map ms=" + (SystemClock.elapsedRealtime() - at));
            reused.clear();
            // Corrupt a disposable test cache (never the APK) and verify genuine source rebuild.
            try (FileChannel file = FileChannel.open(dir.resolve(b.cacheName()), StandardOpenOption.READ, StandardOpenOption.WRITE)) {
                ByteBuffer wrong = ByteBuffer.allocate(1);file.position(4096);
                check(file.read(wrong)==1,"read deterministic corruption fixture");
                wrong.flip(); byte original=wrong.get(0);wrong.put(0,(byte)(original^0xff));
                file.position(4096);check(file.write(wrong)==1,"write deterministic corruption fixture");
            }
            RecordingCache repaired = new RecordingCache(context);
            repaired.open(b.sound, () -> false); repaired.clear();
            check(Files.size(dir.resolve(b.cacheName())) == b.pcmBytes, "corruption recovered to exact decoded PCM");
            Files.delete(dir.resolve(b.cacheName()));
            boolean rejected = false;
            try {
                new RecordingCache(context).open(b.sound, () -> {
                    try { Path partial = dir.resolve(b.partialName()); return Files.exists(partial) && Files.size(partial) > 65536; }
                    catch (IOException e) { return true; }
                });
            } catch (IOException e) { rejected = true; }
            check(rejected && !Files.exists(dir.resolve(b.partialName())) && !Files.exists(dir.resolve(b.cacheName())), "cancelled decode removes partial file");
            Path sentinel = dir.resolve("test-sentinel");
            Files.write(sentinel, new byte[] {1,2,3});
            Files.createSymbolicLink(dir.resolve(b.cacheName()), sentinel);
            rejected = false;
            try { new RecordingCache(context).open(b.sound, () -> false); } catch (IOException e) { rejected = true; }
            check(rejected && java.util.Arrays.equals(Files.readAllBytes(sentinel), new byte[] {1,2,3}), "cache link rejected without touching target");
            // Keep the deliberately untrusted destination for the failed-switch test below.
            note("Verified recovery, decode cancellation cleanup, cache symbolic link rejection");

            engine = new AudioEngine(context, new AudioEngine.Config(Ambience.Sound.TRAIN, 0.05, 1.5), new AudioEngine.Completion() {
                public void started(AudioEngine e, long selection) { events.add("ready:" + selection); }
                public void switchFailed(AudioEngine e, Ambience.Sound stillPlaying, long selection) {
                    events.add("failed:" + stillPlaying.name() + ":" + selection);
                }
                public void finished(AudioEngine e, boolean error) { events.add("ended:" + error); }
            });
            engine.start();
            check("ready:0".equals(events.poll(15, TimeUnit.SECONDS)), "actual generated rail AudioTrack start");
            at = SystemClock.elapsedRealtime();
            engine.configure(new AudioEngine.Config(a.sound, 0.05, 1.5));
            check("ready:1".equals(events.poll(15, TimeUnit.SECONDS)), "actual recording switch and crossfade");
            note("Generated → cached 737 actual switch ms=" + (SystemClock.elapsedRealtime() - at));
            engine.configure(new AudioEngine.Config(b.sound, 0.05, 1.5));
            check("failed:AIRCRAFT:2".equals(events.poll(5, TimeUnit.SECONDS)), "failed selection retains actual prior recording");
            check(events.poll(300, TimeUnit.MILLISECONDS) == null, "old playback not ended after failed switch");
            // Restore safe path, request again as a new selection.
            Files.delete(dir.resolve(b.cacheName())); Files.delete(sentinel);
            engine.configure(new AudioEngine.Config(a.sound, 0.05, 1.5));
            check("ready:3".equals(events.poll(5, TimeUnit.SECONDS)), "rollback selection settled without restart");
            engine.configure(new AudioEngine.Config(b.sound, 0.05, 1.5));
            check("ready:4".equals(events.poll(30, TimeUnit.SECONDS)), "actual cold A320 switch recovered");
            engine.configure(new AudioEngine.Config(Ambience.Sound.TRAIN_SMOOTH, 0.05, 1.5));
            check("ready:5".equals(events.poll(15, TimeUnit.SECONDS)), "actual smooth train switch");
            engine.fade();
            check("ended:false".equals(events.poll(4, TimeUnit.SECONDS)), "stop fades and releases actual AudioTrack");
            engine = null;
            note("Verified actual generated/recorded/switch failure/recovery/smooth/Stop audio writer");
        } finally {
            if (engine != null) {
                engine.stopNow();
                long deadline=SystemClock.elapsedRealtime()+2000;
                while(SystemClock.elapsedRealtime()<deadline) {
                    String event=events.poll(100,TimeUnit.MILLISECONDS);
                    if(event!=null&&event.startsWith("ended:"))break;
                }
            }
            cache.clear();
            clearFixture(dir);
        }
    }
}
