package io.github.tbols2721.ambientsounds;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.media.AudioFormat;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import java.io.InputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.EnumMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.BooleanSupplier;

/** Decode a selected, hash-bound APK asset to the evictable app-private cache, never arbitrary audio. */
final class RecordingCache {
    private static final ReentrantLock LOCK = new ReentrantLock();
    private static final long PREPARE_NANOS = TimeUnit.SECONDS.toNanos(25);
    private static final long DEQUEUE_MICROS = 10_000;
    // Both exact FLAC STREAMINFO blocks declare 4608 sample frames per decoded block.
    static final int MAX_RAW_PACKET_BYTES = 4608 * 4;
    private static final String BITS_PER_SAMPLE = "bits-per-sample";
    private final Context context;
    // One mapping per selected recording per audio session. Unselected files are not decoded or mapped.
    private final EnumMap<RecordingSpec, ByteBuffer> maps = new EnumMap<>(RecordingSpec.class);
    private String lastOpenInfo = "none";
    String lastOpenInfo() { return lastOpenInfo; } // bounded format metadata for disposable instrumentation

    RecordingCache(Context context) { this.context = context.getApplicationContext(); }

    PcmLoop open(Ambience.Sound sound, BooleanSupplier cancelled) throws IOException {
        RecordingSpec spec = RecordingSpec.forSound(sound);
        long deadline = System.nanoTime() + PREPARE_NANOS;
        check(cancelled, deadline);
        ByteBuffer loaded = maps.get(spec);
        if (loaded != null) {
            lastOpenInfo = "verified session mapping";
            return new PcmLoop(sound, loaded.asReadOnlyBuffer(), spec.pcmBytes);
        }
        try {
            while (!LOCK.tryLock(50, TimeUnit.MILLISECONDS)) check(cancelled, deadline);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("recording preparation cancelled", e);
        }
        try {
            check(cancelled, deadline);
            Path dir = context.getCacheDir().toPath().resolve("recorded-audio-v1");
            if (!Files.exists(dir, LinkOption.NOFOLLOW_LINKS)) Files.createDirectory(dir);
            if (!Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)) throw new IOException("recording cache unavailable");
            // A prior process may have been killed during decode. Only exact application-owned names are touched.
            for (RecordingSpec item : RecordingSpec.values()) removePartial(dir.resolve(item.partialName()));
            Path file = dir.resolve(spec.cacheName()), partial = dir.resolve(spec.partialName());
            loaded = verifiedMapping(file, spec, cancelled, deadline);
            String openInfo = "verified cache";
            if (loaded == null) {
                if (Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
                    if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS))
                        throw new IOException("unexpected recording cache entry");
                    Files.delete(file);
                }
                verifyAsset(spec, cancelled, deadline);
                try {
                    openInfo = decode(spec, partial, cancelled, deadline);
                    check(cancelled, deadline);
                    Files.move(partial, file, StandardCopyOption.ATOMIC_MOVE);
                } finally {
                    removePartial(partial);
                }
                loaded = verifiedMapping(file, spec, cancelled, deadline);
                if (loaded == null) throw new IOException("decoded recording verification failed");
            }
            check(cancelled, deadline);
            maps.put(spec, loaded);
            lastOpenInfo = openInfo;
            return new PcmLoop(sound, loaded.asReadOnlyBuffer(), spec.pcmBytes);
        } finally {
            LOCK.unlock();
        }
    }

    /** Called only by the preparation worker after its last request. Playback owns its independent views. */
    void clear() { maps.clear(); }

    private static void removePartial(Path file) throws IOException {
        if (Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
            if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS))
                throw new IOException("unexpected partial recording entry");
            Files.delete(file);
        }
    }
    private static void check(BooleanSupplier cancelled, long deadline) throws IOException {
        if (cancelled.getAsBoolean() || Thread.currentThread().isInterrupted())
            throw new IOException("recording preparation cancelled");
        if (System.nanoTime() - deadline >= 0) throw new IOException("recording preparation timeout");
    }
    private static MessageDigest sha() {
        try { return MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException e) { throw new IllegalStateException("SHA-256 unavailable", e); }
    }
    private static String hex(byte[] data) {
        StringBuilder out = new StringBuilder(data.length * 2);
        for (byte b : data) { out.append(Character.forDigit((b >>> 4) & 15, 16)); out.append(Character.forDigit(b & 15, 16)); }
        return out.toString();
    }
    private ByteBuffer verifiedMapping(Path path, RecordingSpec spec, BooleanSupplier cancelled, long deadline) throws IOException {
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) return null;
        try (FileChannel input = FileChannel.open(path, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)) {
            if (input.size() != spec.pcmBytes) return null;
            ByteBuffer bytes = ByteBuffer.allocate(64 * 1024);
            MessageDigest digest = sha();
            long count = 0;
            while (count < spec.pcmBytes) {
                check(cancelled, deadline);
                bytes.clear();
                int n = input.read(bytes);
                if (n <= 0) return null;
                count += n;
                if (count > spec.pcmBytes) return null;
                bytes.flip(); digest.update(bytes);
            }
            if (input.size() != spec.pcmBytes || !spec.pcmHash.equals(hex(digest.digest()))) return null;
            return input.map(FileChannel.MapMode.READ_ONLY, 0, spec.pcmBytes);
        }
    }
    private void verifyAsset(RecordingSpec spec, BooleanSupplier cancelled, long deadline) throws IOException {
        MessageDigest digest = sha();
        byte[] block = new byte[64 * 1024];
        int count = 0;
        try (InputStream input = context.getAssets().open(spec.assetPath())) {
            int n;
            while ((n = input.read(block)) != -1) {
                check(cancelled, deadline);
                if (n <= 0 || n > spec.assetBytes - count) throw new IOException("recording asset size mismatch");
                count += n; digest.update(block, 0, n);
            }
        }
        if (count != spec.assetBytes || !spec.assetHash.equals(hex(digest.digest())))
            throw new IOException("recording asset integrity mismatch");
    }
    private static int readInt(MediaFormat format, String key) {
        if (!format.containsKey(key)) return -1;
        try { return format.getInteger(key); }
        catch (RuntimeException e) { return -2; } // malformed, not the same as absent
    }
    private static String describe(MediaFormat format) {
        String mime;
        try { mime = format.getString(MediaFormat.KEY_MIME); }
        catch (RuntimeException e) { mime = null; }
        String kind = MediaFormat.MIMETYPE_AUDIO_RAW.equals(mime) ? "audio/raw"
                : MediaFormat.MIMETYPE_AUDIO_FLAC.equals(mime) ? "audio/flac" : "unsupported";
        return kind + " rate=" + readInt(format, MediaFormat.KEY_SAMPLE_RATE)
                + " channels=" + readInt(format, MediaFormat.KEY_CHANNEL_COUNT)
                + " pcm=" + readInt(format, MediaFormat.KEY_PCM_ENCODING)
                + " bits=" + readInt(format, BITS_PER_SAMPLE);
    }
    private static boolean validDimensions(MediaFormat format) {
        return readInt(format, MediaFormat.KEY_SAMPLE_RATE) == Ambience.SAMPLE_RATE
                && readInt(format, MediaFormat.KEY_CHANNEL_COUNT) == 2;
    }
    private static void validateOutput(MediaFormat format) throws IOException {
        if (!validDimensions(format)
                || (format.containsKey(MediaFormat.KEY_PCM_ENCODING)
                    && readInt(format, MediaFormat.KEY_PCM_ENCODING) != AudioFormat.ENCODING_PCM_16BIT)
                || (format.containsKey(BITS_PER_SAMPLE) && readInt(format, BITS_PER_SAMPLE) != 16))
            throw new IOException("unsupported recording PCM format: " + describe(format));
    }

    // Android's native FLACExtractor may decode internally and report audio/raw, not audio/flac.
    // This method is used only with the two pre-verified FLAC APK assets, never arbitrary raw files.
    static boolean extractorProvidesPcm(MediaFormat format) throws IOException {
        String mime;
        try { mime = format.getString(MediaFormat.KEY_MIME); }
        catch (RuntimeException e) { throw new IOException("unsupported recording input: " + describe(format), e); }
        if (!validDimensions(format))
            throw new IOException("unsupported recording input: " + describe(format));
        if (MediaFormat.MIMETYPE_AUDIO_RAW.equals(mime)) {
            validateOutput(format);
            return true;
        }
        if (MediaFormat.MIMETYPE_AUDIO_FLAC.equals(mime)) return false;
        throw new IOException("unsupported recording input: " + describe(format));
    }

    private static void decodeRawTrack(MediaExtractor extractor, VerifiedPcmWriter output,
                                       BooleanSupplier cancelled, long deadline) throws IOException {
        ByteBuffer buffer = ByteBuffer.allocateDirect(MAX_RAW_PACKET_BYTES);
        long previousTime = -1;
        while (true) {
            check(cancelled, deadline);
            buffer.clear();
            int size = extractor.readSampleData(buffer, 0);
            if (size == -1) break;
            long time = extractor.getSampleTime();
            if (size <= 0 || size > MAX_RAW_PACKET_BYTES || (size & 3) != 0
                    || extractor.getSampleTrackIndex() != 0 || time < 0 || time <= previousTime)
                throw new IOException("invalid already-decoded recording packet");
            previousTime = time;
            buffer.limit(size).position(0);
            output.append(buffer);
            if (!extractor.advance()) break;
        }
        output.verifyComplete();
    }

    private String decode(RecordingSpec spec, Path partial, BooleanSupplier cancelled, long deadline) throws IOException {
        MediaExtractor extractor = new MediaExtractor();
        MediaCodec codec = null;
        boolean started = false;
        try (AssetFileDescriptor asset = context.getAssets().openFd(spec.assetPath());
             FileChannel file = FileChannel.open(partial, StandardOpenOption.WRITE, StandardOpenOption.CREATE_NEW,
                     LinkOption.NOFOLLOW_LINKS)) {
            if (asset.getLength() != spec.assetBytes) throw new IOException("recording asset bounds mismatch");
            extractor.setDataSource(asset.getFileDescriptor(), asset.getStartOffset(), asset.getLength());
            if (extractor.getTrackCount() != 1) throw new IOException("invalid recording track count");
            MediaFormat format = extractor.getTrackFormat(0);
            boolean alreadyPcm = extractorProvidesPcm(format);
            String routeInfo = describe(format);
            extractor.selectTrack(0);
            VerifiedPcmWriter output = new VerifiedPcmWriter(file, spec.pcmBytes, spec.pcmHash,
                    () -> check(cancelled, deadline));
            if (alreadyPcm) {
                decodeRawTrack(extractor, output, cancelled, deadline);
                return "extractor PCM: " + routeInfo;
            }
            format.setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT);
            codec = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_AUDIO_FLAC);
            codec.configure(format, null, null, 0);
            codec.start(); started = true;
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            boolean inputEnded = false, outputEnded = false, validated = false;
            while (!outputEnded) {
                check(cancelled, deadline);
                if (!inputEnded) {
                    int index = codec.dequeueInputBuffer(DEQUEUE_MICROS);
                    if (index >= 0) {
                        ByteBuffer buffer = codec.getInputBuffer(index);
                        if (buffer == null) throw new IOException("recording input buffer unavailable");
                        buffer.clear();
                        int size = extractor.readSampleData(buffer, 0);
                        if (size < 0) {
                            codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inputEnded = true;
                        } else {
                            if (size == 0 || size > buffer.capacity() || extractor.getSampleTime() < 0)
                                throw new IOException("unexpected recording packet");
                            codec.queueInputBuffer(index, 0, size, extractor.getSampleTime(), 0);
                            extractor.advance();
                        }
                    }
                }
                int index = codec.dequeueOutputBuffer(info, DEQUEUE_MICROS);
                if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    validateOutput(codec.getOutputFormat()); validated = true;
                } else if (index >= 0) {
                    try {
                        if (!validated) { validateOutput(codec.getOutputFormat(index)); validated = true; }
                        if (info.size < 0 || info.offset < 0 || (info.size & 3) != 0
                                || info.size > output.remaining())
                            throw new IOException("recording decode exceeds expected PCM bounds");
                        if (info.size != 0) {
                            if ((info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0)
                                throw new IOException("unexpected codec configuration bytes");
                            ByteBuffer buffer = codec.getOutputBuffer(index);
                            if (buffer == null || info.offset > buffer.capacity() - info.size)
                                throw new IOException("recording output buffer unavailable");
                            ByteBuffer bytes = buffer.duplicate();
                            bytes.limit(info.offset + info.size).position(info.offset);
                            output.append(bytes);
                        }
                        outputEnded = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                    } finally { codec.releaseOutputBuffer(index, false); }
                }
                // INFO_TRY_AGAIN_LATER and buffer-array updates need no action; deadline is absolute.
            }
            if (!inputEnded || !validated) throw new IOException("recording codec did not complete correctly");
            output.verifyComplete();
            return "codec PCM: " + routeInfo;
        } finally {
            try {
                if (codec != null) {
                    try { if (started) codec.stop(); } finally { codec.release(); }
                }
            } finally { extractor.release(); }
        }
    }
}
