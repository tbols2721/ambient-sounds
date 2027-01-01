package io.github.tbols2721.ambientsounds;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

public final class DspTest {
    private static final int N=Ambience.SAMPLE_RATE*6;
    private static void check(boolean value,String label){if(!value)throw new AssertionError(label);}
    private static Ambience.Source source(Ambience.Sound sound, long seed) {
        Ambience.Source s=Ambience.procedural(sound,seed);
        if(s instanceof RailSource)((RailSource)s).warm(()->false);
        return s;
    }
    private static short[] render(Ambience.Sound sound,double volume,double bass) {
        Ambience a=new Ambience(source(sound,1234567));a.configure(volume,bass);
        a.render(new short[Ambience.SAMPLE_RATE*4]);
        short[] frames=new short[N*2];a.render(frames);return frames;
    }
    private static double rms(short[] s){double total=0;for(short sample:s){double x=sample/32768.0;total+=x*x;}return Math.sqrt(total/s.length);}
    private static double mean(short[] s){long total=0;for(short x:s)total+=x;return total/(s.length*32768.0);}
    private static double lowEnergy(short[] s){
        double y=0,total=0,a=Ambience.coefficient(140);
        for(int i=0;i<s.length;i+=2){y+=a*(s[i]/32768.0-y);total+=y*y;}
        return total/(s.length/2);
    }
    private static double deltaEnergy(short[] s){
        double sum=0;for(int i=2;i<s.length;i+=2){double x=(s[i]-s[i-2])/32768.0;sum+=x*x;}
        return sum/(s.length/2);
    }
    private static double correlation(short[] s) {
        double lr=0,l=0,r=0;
        for(int i=0;i<s.length;i+=2){lr+=(double)s[i]*s[i+1];l+=(double)s[i]*s[i];r+=(double)s[i+1]*s[i+1];}
        return lr/Math.sqrt(l*r);
    }
    public static void main(String[] args){
        short[][] all=new short[Ambience.Sound.values().length][];
        for(Ambience.Sound s:Ambience.Sound.values()){
            if(s.recorded())continue; // Actual immutable recording path verified by installed Android instrumentation.
            short[] frames=render(s,1,4);all[s.ordinal()]=frames;
            check(Arrays.equals(frames,render(s,1,4)),s+" reproducible");
            int peak=0;for(short x:frames)peak=Math.max(peak,Math.abs((int)x));
            check(peak<29199,s+" peak ceiling");check(Math.abs(mean(frames))<0.005,s+" near zero DC");
            check(rms(frames)>0.006,s+" non-silent");
            double plain=lowEnergy(render(s,1,0));check(lowEnergy(frames)>plain*1.1,s+" bass adjustment increases bass energy");
            System.out.printf(java.util.Locale.ROOT,"%s: peak %.1f dBFS, RMS %.1f dBFS, low-energy ratio %.2f%n",s,
                    20*Math.log10(peak/32768.0),20*Math.log10(rms(frames)),lowEnergy(frames)/plain);
        }
        double white=deltaEnergy(all[Ambience.Sound.WHITE.ordinal()])/Math.pow(rms(all[Ambience.Sound.WHITE.ordinal()]),2);
        double pink=deltaEnergy(all[Ambience.Sound.PINK.ordinal()])/Math.pow(rms(all[Ambience.Sound.PINK.ordinal()]),2);
        double brown=deltaEnergy(all[Ambience.Sound.BROWN.ordinal()])/Math.pow(rms(all[Ambience.Sound.BROWN.ordinal()]),2);
        check(white>pink&&pink>brown,"white, pink and brown are progressively low weighted");
        short[] deep=render(Ambience.Sound.TRAIN,1,0), smooth=render(Ambience.Sound.TRAIN_SMOOTH,1,0);
        check(correlation(deep)>0.9&&correlation(deep)<0.999,"deep stereo width");
        check(correlation(smooth)>0.75&&correlation(smooth)<correlation(deep),"smooth stereo distinct");
        check(lowEnergy(deep)/Math.pow(rms(deep),2)>lowEnergy(smooth)/Math.pow(rms(smooth),2),"deep texture low-band distinction");
        check(!Arrays.equals(Arrays.copyOfRange(deep,0,96000),Arrays.copyOfRange(deep,96000,192000)),"no finite replay");
        double level=20*Math.log10(rms(deep));check(level>-39&&level<-27,"gen rail audition RMS band");
        Ambience a=new Ambience(source(Ambience.Sound.TRAIN,99)),b=new Ambience(source(Ambience.Sound.TRAIN,99));
        a.configure(0.25,1.5);b.configure(0.25,1.5);
        short[] block=new short[1920], split=new short[1920];
        a.render(block);
        for(int i=0;i<split.length;i+=2){short[] frame=new short[2];b.render(frame);split[i]=frame[0];split[i+1]=frame[1];}
        check(Arrays.equals(block,split),"continuous sample/block boundaries");
        a.switchTo(source(Ambience.Sound.TRAIN_SMOOTH,100));
        boolean rejected=false;try{a.switchTo(source(Ambience.Sound.WHITE,101));}catch(IllegalArgumentException e){rejected=true;}
        check(rejected,"avoid restarting an in-flight mix");
        a.render(new short[Ambience.CROSSFADE_FRAMES*2]);check(!a.transitioning()&&a.sound()==Ambience.Sound.TRAIN_SMOOTH,"exact transition length");
        a.fadeOut();a.render(new short[Ambience.SAMPLE_RATE*2]);check(a.silent(),"fade completes within one second");
        a.configure(Double.NaN,Double.POSITIVE_INFINITY);
        a.render(new short[Ambience.SAMPLE_RATE*2]);a.render(block);
        check(rms(block)<0.001,"untrusted nonfinite gain clamped");
        ByteBuffer pcm=ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN);
        pcm.putShort((short)100).putShort((short)-100).putShort((short)200).putShort((short)-200)
            .putShort((short)300).putShort((short)-300).flip();
        PcmLoop loop=new PcmLoop(Ambience.Sound.AIRCRAFT,pcm,12);
        double[] frame=new double[2];
        for(int i=0;i<12;i++){loop.frame(frame);check(frame[0]==100*(1+i%3)/32768.0&&frame[1]==-frame[0],"exact stereo PCM loop");}
        rejected=false;try{new PcmLoop(Ambience.Sound.AIRCRAFT,pcm,8);}catch(IllegalArgumentException e){rejected=true;}
        check(rejected,"wrong PCM length rejected");
        rejected=false;try{Ambience.procedural(Ambience.Sound.AIRCRAFT,1);}catch(IllegalArgumentException e){rejected=true;}
        check(rejected,"no synthetic substitution for recording");
        // Ten seconds of rendered source at each seed; report host CPU-only throughput, not device performance.
        for(Ambience.Sound s:new Ambience.Sound[]{Ambience.Sound.TRAIN,Ambience.Sound.TRAIN_SMOOTH}){
            long start=System.nanoTime();Ambience x=new Ambience(source(s,456));x.configure(1,1.5);
            for(int i=0;i<500;i++)x.render(block);
            System.out.printf(java.util.Locale.ROOT,"%s 10s stereo host render incl 4s warm %.3fs%n",s,(System.nanoTime()-start)/1e9);
        }
        System.out.println("DSP acceptance passed");
    }
}
