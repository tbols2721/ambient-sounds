package io.github.tbols2721.ambientsounds;
import java.util.Random;
import java.util.function.BooleanSupplier;

/** Original continuous nonmusical rail texture with independent Gaussian noise bands.
 * The coefficients and scales reproduce the audition's spectral model, not its finite waveform.
 */
final class RailSource implements Ambience.Source {

    private static final double[][][] DEEP_SOS = {
        {{1.7849863253573451e-08,3.5699726507146903e-08,1.7849863253573451e-08,1,-1.994741783385021,0.99477767233477798},{1,0,-1,1,-1.9963691503369114,0.99644550292918632},{1,-2,1,1,-1.9983093424128686,0.99832625578641432}},
        {{9.5290520011387506e-08,1.9058104002277501e-07,9.5290520011387506e-08,1,-1.9907290758303831,0.99087874653347263},{1,0,-1,1,-1.9937195731509845,0.99400565370041394},{1,-2,1,1,-1.9967757664181041,0.99685442776481059}},
        {{6.0561544540807039e-07,1.2112308908161408e-06,6.0561544540807039e-07,1,-1.9826165075264268,0.98312620296886433},{1,0,-1,1,-1.98790772869912,0.98888598593956456},{1,-2,1,1,-1.9939089042125899,0.99417670811227254}},
        {{3.9939923564210135e-06,7.987984712842027e-06,3.9939923564210135e-06,1,-1.9665309041607384,0.96843305208364283},{1,0,-1,1,-1.9756954725912352,0.9792894551061373},{1,-2,1,1,-1.9878995420490237,0.98892215679315554}},
        {{3.2860301524439227e-05,6.5720603048878453e-05,3.2860301524439227e-05,1,-1.9295111058810452,0.93660220799206162},{1,0,-1,1,-1.9439109556031973,0.9577877840774992},{1,-2,1,1,-1.9742110178914969,0.97794933717730559}},
    };
    private static final double[] DEEP_NORM = {2.9316167457929581,9.7441071370068411,10.284848062065063,2.8854434696908196,0.52446987778482856};
    private static final double[] DEEP_SIDE = {0.050000000000000003,0.080000000000000002,0.12,0.16,0.20000000000000001};
    private static final double[][][] SMOOTH_SOS = {
        {{2.5398554777151242e-08,5.0797109554302483e-08,2.5398554777151242e-08,1,-1.9940883548947732,0.99412679480935784},{1,0,-1,1,-1.99583313078706,0.99592038823406248},{1,-2,1,1,-1.998182126605839,0.99819911044217668}},
        {{1.4205608170642091e-07,2.8411216341284183e-07,1.4205608170642091e-07,1,-1.9894218223718985,0.98958247531875398},{1,0,-1,1,-1.9926710764464717,0.99299913602338197},{1,-2,1,1,-1.9964804546068819,0.99655953719542378}},
        {{1.1886981415371581e-06,2.3773962830743162e-06,1.1886981415371581e-06,1,-1.9782983023610523,0.97888778095420825},{1,0,-1,1,-1.9843319458681894,0.98559052042846185},{1,-2,1,1,-1.9929226693823874,0.99320167763478706}},
        {{8.4126626327520745e-06,1.6825325265504149e-05,8.4126626327520745e-06,1,-1.957290646665556,0.95959391168503116},{1,0,-1,1,-1.9676918824430154,0.97252492141855962},{1,-2,1,1,-1.9856011472548283,0.98672097328937791}},
        {{5.0775659210893521e-05,0.00010155131842178704,5.0775659210893521e-05,1,-1.9184238752924063,0.92682096589813301},{1,0,-1,1,-1.9333947198306711,0.95054407993543444},{1,-2,1,1,-1.9708876075421227,0.97514942945046346}},
        {{0.00041654613907574794,0.00083309227815149588,0.00041654613907574794,1,-1.8240780689136813,0.85408068546346683},{1,0,-1,1,-1.8340795285713269,0.89912385556381047},{1,-2,1,1,-1.9359867592057487,0.95082982444674458}},
    };
    private static final double[] SMOOTH_NORM = {5.9708256374323474,9.2706020263008622,5.6867684462065418,4.1788522449589696,2.1778092374495981,0.87447957849780045};
    private static final double[] SMOOTH_SIDE = {0.10000000000000001,0.14000000000000001,0.20000000000000001,0.25,0.29999999999999999,0.29999999999999999};

    private static final double ENV_B = 1.5053238196196858e-5;
    private static final double ENV_FEEDBACK = 0.9999698935236077, ENV_RMS = 0.0041183238132823565;
    private final Ambience.Sound sound;
    private final Random rng;
    private final double[][][] sos;
    private final double[] norm, side;
    private final double[][][] stateMid, stateSide;
    private final double scale;
    private double envPrevious, envOutput;

    RailSource(Ambience.Sound sound, long seed) {
        if (sound != Ambience.Sound.TRAIN && sound != Ambience.Sound.TRAIN_SMOOTH)
            throw new IllegalArgumentException("rail source required");
        this.sound = sound;
        boolean deep = sound == Ambience.Sound.TRAIN;
        rng = new Random(seed);
        sos = deep ? DEEP_SOS : SMOOTH_SOS;
        norm = deep ? DEEP_NORM : SMOOTH_NORM;
        side = deep ? DEEP_SIDE : SMOOTH_SIDE;
        stateMid = new double[sos.length][3][2];
        stateSide = new double[sos.length][3][2];
        scale = 0.027 * Math.pow(10, (deep ? -0.37 : -0.8) / 20.0);
    }

    /** Warm the filter state off the audio thread. The same persistent state continues into playback. */
    void warm(BooleanSupplier cancelled) {
        double[] discard = new double[2];
        for (int i = 0; i < Ambience.SAMPLE_RATE * 4; i++) {
            if ((i & 1023) == 0 && cancelled.getAsBoolean()) throw new IllegalStateException("preparation cancelled");
            frame(discard);
        }
    }

    @Override public Ambience.Sound sound() { return sound; }
    private static double filter(double x, double[][] sections, double[][] z) {
        for (int j = 0; j < sections.length; j++) {
            double[] a = sections[j], s = z[j];
            double y = a[0] * x + s[0];
            s[0] = a[1] * x - a[4] * y + s[1];
            s[1] = a[2] * x - a[5] * y;
            x = y;
        }
        return x;
    }

    @Override public void frame(double[] stereo) {
        double left = 0, right = 0;
        for (int i = 0; i < sos.length; i++) {
            double mid = norm[i] * filter(rng.nextGaussian(), sos[i], stateMid[i]);
            double width = norm[i] * side[i] * filter(rng.nextGaussian(), sos[i], stateSide[i]);
            left += mid + width; right += mid - width;
        }
        double noise = rng.nextGaussian();
        envOutput = ENV_B * (noise + envPrevious) + ENV_FEEDBACK * envOutput;
        envPrevious = noise;
        double envelope = scale * (1 + 0.018 * Math.tanh(envOutput / ENV_RMS));
        stereo[0] = left * envelope;
        stereo[1] = right * envelope;
    }
}
