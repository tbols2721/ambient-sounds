package io.github.tbols2721.ambientsounds;

public final class DspTest {
    private static final int N=Ambience.SAMPLE_RATE*6;
    private static void check(boolean value,String label){if(!value)throw new AssertionError(label);}
    private static short[] render(Ambience.Sound sound,double volume,double bass){
        Ambience a=new Ambience(1234567);a.configure(sound,volume,bass);
        for(int i=0;i<Ambience.SAMPLE_RATE*2;i++)a.sample();
        short[] frames=new short[N];a.render(frames);return frames;
    }
    private static double rms(short[] s){double total=0;for(short sample:s){double x=sample/32768.0;total+=x*x;}return Math.sqrt(total/s.length);}
    private static double mean(short[] s){long total=0;for(short x:s)total+=x;return total/(s.length*32768.0);}
    private static double lowEnergy(short[] s){
        double y=0,total=0,a=Ambience.coefficient(140);
        for(short x:s){y+=a*(x/32768.0-y);total+=y*y;}
        return total/s.length;
    }
    private static double deltaEnergy(short[] s){
        double sum=0;for(int i=1;i<s.length;i++){double x=(s[i]-s[i-1])/32768.0;sum+=x*x;}
        return sum/s.length;
    }
    public static void main(String[] args){
        short[][] all=new short[Ambience.Sound.values().length][];
        for(Ambience.Sound s:Ambience.Sound.values()){
            short[] frames=render(s,1,4);all[s.ordinal()]=frames;
            check(java.util.Arrays.equals(frames,render(s,1,4)),s+" reproducible");
            int peak=0;for(short x:frames)peak=Math.max(peak,Math.abs((int)x));
            check(peak<29199,s+" peak ceiling");check(Math.abs(mean(frames))<0.005,s+" near zero DC");
            check(rms(frames)>0.006,s+" non-silent");
            double plain=lowEnergy(render(s,1,0));check(lowEnergy(frames)>plain*1.1,s+" bass adjustment increases bass energy");
            System.out.printf(java.util.Locale.ROOT,"%s: peak %.1f dBFS, RMS %.1f dBFS, low-energy ratio %.2f%n",s,
                20*Math.log10(peak/32768.0),20*Math.log10(rms(frames)),lowEnergy(frames)/plain);
        }
        // Broad spectral discrimination, not an acoustic dB SPL assurance.
        double white=deltaEnergy(all[Ambience.Sound.WHITE.ordinal()])/Math.pow(rms(all[Ambience.Sound.WHITE.ordinal()]),2);
        double pink=deltaEnergy(all[Ambience.Sound.PINK.ordinal()])/Math.pow(rms(all[Ambience.Sound.PINK.ordinal()]),2);
        double brown=deltaEnergy(all[Ambience.Sound.BROWN.ordinal()])/Math.pow(rms(all[Ambience.Sound.BROWN.ordinal()]),2);
        check(white>pink&&pink>brown,"white, pink and brown are progressively low weighted");
        Ambience a=new Ambience(99),b=new Ambience(99);
        a.configure(Ambience.Sound.TRAIN,0.25,1.5);b.configure(Ambience.Sound.TRAIN,0.25,1.5);
        short[] block=new short[960];a.render(block);
        for(short x:block)check(x==b.sample(),"continuous sample/block boundaries");
        for(int i=0;i<48000;i++){a.sample();b.sample();}
        a.configure(Ambience.Sound.WHITE,1,4);a.configure(Ambience.Sound.BROWN,1,4);b.configure(Ambience.Sound.BROWN,1,4);
        for(int i=0;i<4800;i++)check(a.sample()==b.sample(),"rapid switch before next sample");
        a.fadeOut();for(int i=0;i<Ambience.SAMPLE_RATE;i++)a.sample();check(a.silent(),"fade completes within one second");
        a.configure(Ambience.Sound.WHITE,Double.NaN,Double.POSITIVE_INFINITY);
        for(int i=0;i<Ambience.SAMPLE_RATE;i++)a.sample();
        check(Math.abs(a.sample())<1000,"untrusted nonfinite gain clamped");
        System.out.println("DSP acceptance passed");
    }
}
