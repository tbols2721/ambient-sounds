package io.github.tbols2721.ambientsounds;

/** Stereo mixer. Sources produce continuous frame streams; only the mixer owns gain, bass and fades. */
public final class Ambience {
    public static final int SAMPLE_RATE = 48_000;
    public enum Sound {
        AIRCRAFT("737 cabin"), TRAIN("Deep rail"), WHITE("White noise"),
        PINK("Pink noise"), BROWN("Brown noise"), AIRCRAFT_A320("A320 cabin"), TRAIN_SMOOTH("Smooth rail");
        public final String label;
        Sound(String label) { this.label = label; }
        public static Sound parse(String name) {
            try { return valueOf(name); } catch (RuntimeException ignored) { return AIRCRAFT; }
        }
        public boolean recorded() { return this == AIRCRAFT || this == AIRCRAFT_A320; }
    }

    interface Source {
        Sound sound();
        void frame(double[] stereo);
    }

    static final int CROSSFADE_FRAMES = SAMPLE_RATE / 2;
    static final double HP = coefficient(28), BASS = coefficient(125);
    private final double[] currentFrame = new double[2], incomingFrame = new double[2], low = new double[2];
    private Source current, incoming;
    private int transition;
    private double gain, bass, targetGain, targetBass;
    private boolean fadingOut;

    Ambience(Source initial) {
        if (initial == null) throw new IllegalArgumentException("initial source required");
        current = initial;
    }

    static double coefficient(double hz) { return 1.0 - Math.exp(-2 * Math.PI * hz / SAMPLE_RATE); }
    static double clamp(double v, double lo, double hi) {
        return Double.isFinite(v) ? Math.max(lo, Math.min(hi, v)) : lo;
    }

    void configure(double volume, double bassDb) {
        targetGain = clamp(volume, 0, 1);
        targetBass = Math.pow(10, clamp(bassDb, 0, 4) / 20.0) - 1.0;
    }
    void fadeOut() { targetGain = 0; fadingOut = true; }
    boolean silent() { return fadingOut && gain < 0.0005; }
    Sound sound() { return current.sound(); }
    boolean transitioning() { return incoming != null; }

    /** Finish an in-progress transition before accepting the next selection. */
    void switchTo(Source next) {
        if (next == null || incoming != null || next.sound() == current.sound())
            throw new IllegalArgumentException("invalid source transition");
        incoming = next;
        transition = 0;
    }

    private short sample(double raw, int channel) {
        low[channel] += BASS * (raw - low[channel]);
        double boosted = (raw + bass * low[channel]) * gain;
        double amplitude = Math.abs(boosted);
        if (amplitude > 0.65)
            amplitude = 0.65 + 0.22 * (amplitude - 0.65) / (0.22 + amplitude - 0.65);
        return (short) Math.round(Math.copySign(amplitude, boosted) * 32767);
    }

    void render(short[] stereo) {
        if ((stereo.length & 1) != 0) throw new IllegalArgumentException("stereo frame alignment");
        for (int i = 0; i < stereo.length; i += 2) {
            current.frame(currentFrame);
            if (incoming != null) {
                incoming.frame(incomingFrame);
                // Smooth equal-power transition between independently running textures.
                double phase = (Math.PI / 2) * transition / (CROSSFADE_FRAMES - 1);
                double a = Math.cos(phase), b = Math.sin(phase);
                currentFrame[0] = a * currentFrame[0] + b * incomingFrame[0];
                currentFrame[1] = a * currentFrame[1] + b * incomingFrame[1];
                if (++transition == CROSSFADE_FRAMES) { current = incoming; incoming = null; }
            }
            gain += (fadingOut ? 0.00028 : 0.00012) * (targetGain - gain);
            bass += 0.0007 * (targetBass - bass);
            stereo[i] = sample(currentFrame[0], 0);
            stereo[i + 1] = sample(currentFrame[1], 1);
        }
    }

    static Source procedural(Sound sound, long seed) {
        if (sound.recorded()) throw new IllegalArgumentException("recorded source requires a verified asset");
        if (sound == Sound.TRAIN || sound == Sound.TRAIN_SMOOTH) return new RailSource(sound, seed);
        return new NoiseSource(sound, (int) seed);
    }

    /** Preserve the original white, pink and brown sound levels and spectra. */
    private static final class NoiseSource implements Source {
        private static final double[] POLES = {coefficient(30), coefficient(90), coefficient(270),
                coefficient(810), coefficient(2430), coefficient(7290)};
        private static final double BROWN = coefficient(42);
        private final double[] bands = new double[POLES.length];
        private final Sound sound;
        private int rng;
        private double brown, dc;
        NoiseSource(Sound sound, int seed) { this.sound = sound; rng = seed == 0 ? 0x14782a5 : seed; }
        @Override public Sound sound() { return sound; }
        private double nextNoise() {
            int x = rng; x ^= x << 13; x ^= x >>> 17; x ^= x << 5; rng = x;
            return Integer.toUnsignedLong(x) / 2147483648.0 - 1.0;
        }
        @Override public void frame(double[] stereo) {
            double white = nextNoise(), pink = 0.10 * white;
            for (int i = 0; i < bands.length; i++) {
                bands[i] += POLES[i] * (white - bands[i]); pink += bands[i] / 2.7;
            }
            brown += BROWN * (white - brown);
            nextNoise(); // Maintain the two PRNG draws per frame of the original noise renderer.
            double raw = sound == Sound.WHITE ? 0.35 * white : sound == Sound.PINK ? 0.45 * pink : 0.52 * brown * 5.0;
            dc += HP * (raw - dc);
            stereo[0] = stereo[1] = raw - dc;
        }
    }
}
