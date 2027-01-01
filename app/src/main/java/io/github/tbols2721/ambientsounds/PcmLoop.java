package io.github.tbols2721.ambientsounds;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.ShortBuffer;

/** Frame-aligned read-only stereo PCM decoder output. No decoder restart at a loop seam. */
final class PcmLoop implements Ambience.Source {
    private final Ambience.Sound sound;
    private final ShortBuffer data;
    private int position;

    PcmLoop(Ambience.Sound sound, ByteBuffer bytes, int expectedBytes) {
        if (!sound.recorded() || expectedBytes <= 0 || (expectedBytes & 3) != 0 || bytes.remaining() != expectedBytes)
            throw new IllegalArgumentException("invalid recorded PCM");
        this.sound = sound;
        data = bytes.slice().asReadOnlyBuffer().order(ByteOrder.LITTLE_ENDIAN).asShortBuffer();
    }
    @Override public Ambience.Sound sound() { return sound; }
    @Override public void frame(double[] stereo) {
        stereo[0] = data.get(position++) / 32768.0;
        stereo[1] = data.get(position++) / 32768.0;
        if (position == data.limit()) position = 0;
    }
}
