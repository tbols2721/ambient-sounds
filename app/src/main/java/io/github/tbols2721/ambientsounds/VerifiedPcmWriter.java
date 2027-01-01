package io.github.tbols2721.ambientsounds;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/** Shared exact frame/length/hash gate for already decoded and codec-decoded PCM. */
final class VerifiedPcmWriter {
    interface Check { void run() throws IOException; }
    private final FileChannel file;
    private final int expectedBytes;
    private final String expectedHash;
    private final MessageDigest digest;
    private final Check check;
    private int bytes;
    private boolean finished;

    VerifiedPcmWriter(FileChannel file, int expectedBytes, String expectedHash, Check check) throws IOException {
        if (expectedBytes <= 0 || (expectedBytes & 3) != 0 || file.size() != 0 || file.position() != 0)
            throw new IOException("invalid recording PCM destination");
        this.file = file; this.expectedBytes = expectedBytes; this.expectedHash = expectedHash; this.check = check;
        try { digest = MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException e) { throw new IllegalStateException("SHA-256 unavailable", e); }
    }
    int remaining() { return expectedBytes - bytes; }
    void append(ByteBuffer data) throws IOException {
        int count = data.remaining();
        if (finished || count <= 0 || (count & 3) != 0 || count > remaining() || file.position() != bytes)
            throw new IOException("recording decode exceeds expected PCM bounds");
        check.run();
        digest.update(data.duplicate());
        while (data.hasRemaining()) {
            check.run();
            if (file.write(data) <= 0) throw new IOException("recording cache write failed");
        }
        bytes += count;
    }
    void verifyComplete() throws IOException {
        check.run();
        if (finished || bytes != expectedBytes || file.size() != expectedBytes || file.position() != expectedBytes)
            throw new IOException("recording decoded PCM length mismatch");
        finished = true;
        StringBuilder hex = new StringBuilder(64);
        for (byte b : digest.digest()) {
            hex.append(Character.forDigit((b >>> 4) & 15, 16)); hex.append(Character.forDigit(b & 15, 16));
        }
        if (!expectedHash.contentEquals(hex)) throw new IOException("recording decoded PCM integrity mismatch");
    }
}
