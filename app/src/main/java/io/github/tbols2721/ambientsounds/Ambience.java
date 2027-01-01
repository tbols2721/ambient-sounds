package io.github.tbols2721.ambientsounds;

/** Original procedural, nonmusical ambience. No recordings, network, or platform dependency. */
public final class Ambience {
    public static final int SAMPLE_RATE = 48_000;
    public enum Sound {
        AIRCRAFT("Aircraft cabin"), TRAIN("Train interior"), WHITE("White noise"),
        PINK("Pink noise"), BROWN("Brown noise");
        public final String label;
        Sound(String label) { this.label = label; }
        public static Sound parse(String name) {
            try { return valueOf(name); } catch (RuntimeException ignored) { return AIRCRAFT; }
        }
    }
    // Independent one-pole noise bands. Their sum approximates pink noise over
    // the audible working band; no periodically repeated audio asset.
    private static final double[] POLES = {
        coefficient(30), coefficient(90), coefficient(270), coefficient(810),
        coefficient(2430), coefficient(7290)
    };
    private static final double HP = coefficient(28), BASS = coefficient(125);
    private static final double SLOW = coefficient(0.35), BODY = coefficient(190), AIR = coefficient(3800);
    private final double[] bands = new double[POLES.length];
    private int rng;
    private double brown, airflow, body, trend, dc, low, gain, bass;
    private double targetGain, targetBass;
    private Sound sound = Sound.AIRCRAFT;
    private final double[] weights = {1,0,0,0,0};
    private static final Sound[] ALL = Sound.values();
    private boolean fadingOut;
    public Ambience(int seed) { rng = seed == 0 ? 0x14782a5 : seed; }
    static double coefficient(double hz) { return 1.0 - Math.exp(-2 * Math.PI * hz / SAMPLE_RATE); }
    static double clamp(double v, double lo, double hi) { return Double.isFinite(v) ? Math.max(lo, Math.min(hi, v)) : lo; }
    private double nextNoise() {
        int x = rng; x ^= x << 13; x ^= x >>> 17; x ^= x << 5; rng = x;
        return Integer.toUnsignedLong(x) / 2147483648.0 - 1.0;
    }
    public void configure(Sound next, double volume, double bassDb) {
        if (next != null) sound = next;
        targetGain = clamp(volume, 0, 1);
        targetBass = Math.pow(10, clamp(bassDb, 0, 4) / 20.0) - 1.0;
        fadingOut = false;
    }
    public void fadeOut() { targetGain = 0; fadingOut = true; }
    public boolean silent() { return fadingOut && gain < 0.0005; }
    private double profile(Sound s, double white, double pink, double rumble) {
        switch (s) {
            case WHITE: return 0.35 * white;
            case PINK: return 0.45 * pink;
            case BROWN: return 0.52 * rumble;
            case TRAIN:
                return (0.62 * rumble + 0.19 * body + 0.095 * airflow) * (0.85 + 0.10 * trend);
            default:
                return 0.43 * rumble + 0.20 * body + 0.16 * airflow;
        }
    }
    public short sample() {
        double white = nextNoise();
        double pink = 0.10 * white;
        for (int i = 0; i < bands.length; i++) {
            bands[i] += POLES[i] * (white - bands[i]);
            pink += bands[i] / 2.7;
        }
        brown += coefficientBrown * (white - brown);
        // Low-frequency random texture with softly varying envelope; no impulses.
        body += BODY * (white - body);
        airflow += AIR * (white - airflow);
        trend += SLOW * (nextNoise() * 75.0 - trend);
        double rumble = brown * 5.0;
        double raw = 0;
        // Slew all weights; successive rapid changes never reset the current mix.
        for(int i=0;i<weights.length;i++){
            weights[i] += 0.00025 * ((ALL[i]==sound?1.0:0.0)-weights[i]);
            raw += weights[i] * profile(ALL[i],white,pink,rumble);
        }
        dc += HP * (raw - dc);
        double clean = raw - dc;
        low += BASS * (clean - low);
        bass += 0.0007 * (targetBass - bass);
        // A slow gain slew avoids sharp transients on start, stop or settings.
        gain += (fadingOut ? 0.00028 : 0.00012) * (targetGain - gain);
        double boosted = (clean + bass * low) * gain;
        // Soft ceiling: identity in normal range; monotonic bounded compression
        // above 0.65, never reaches hard clipping (ceiling < -1 dBFS).
        double amplitude = Math.abs(boosted);
        if (amplitude > 0.65) amplitude = 0.65 + 0.22 * (amplitude - 0.65) / (0.22 + amplitude - 0.65);
        return (short) Math.round(Math.copySign(amplitude, boosted) * 32767);
    }
    private static final double coefficientBrown = coefficient(42);
    public void render(short[] target) { for (int i = 0; i < target.length; i++) target[i] = sample(); }
}
