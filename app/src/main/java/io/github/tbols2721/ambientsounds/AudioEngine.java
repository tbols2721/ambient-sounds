package io.github.tbols2721.ambientsounds;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.os.Process;
import java.util.concurrent.atomic.AtomicReference;

/** A single blocking writer. Only its thread owns, releases or rebuilds AudioTrack. */
final class AudioEngine {
    static final AudioAttributes ATTRIBUTES = new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build();
    interface Completion { void started(AudioEngine engine); void finished(AudioEngine engine, boolean error); }
    static final class Config {
        final Ambience.Sound sound; final double volume, bass;
        Config(Ambience.Sound sound,double volume,double bass){this.sound=sound;this.volume=volume;this.bass=bass;}
    }
    private final AtomicReference<Config> config;
    private final Completion complete;
    private volatile boolean running=true, fading;
    private volatile AudioTrack track;
    AudioEngine(Config initial, Completion complete) { config=new AtomicReference<>(initial);this.complete=complete; }
    void start() { new Thread(this::run,"ambient-audio").start(); }
    void configure(Config c) { config.set(c); }
    void fade() { fading=true; }
    void stopNow() {
        running=false;
        AudioTrack current=track;
        if(current!=null) try { current.pause(); } catch (IllegalStateException ignored) {}
    }
    private void run() {
        boolean error=false;
        AudioTrack local=null;
        try {
            Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO);
            int min=AudioTrack.getMinBufferSize(Ambience.SAMPLE_RATE,AudioFormat.CHANNEL_OUT_MONO,AudioFormat.ENCODING_PCM_16BIT);
            if(min<=0) throw new IllegalStateException("audio buffer unavailable");
            int buffer=Math.max(min*2,Ambience.SAMPLE_RATE*2/5);
            local=new AudioTrack.Builder().setAudioAttributes(ATTRIBUTES)
                    .setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(Ambience.SAMPLE_RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setTransferMode(AudioTrack.MODE_STREAM).setBufferSizeInBytes(buffer).build();
            if(local.getState()!=AudioTrack.STATE_INITIALIZED) throw new IllegalStateException("audio not initialized");
            track=local;
            if(!running)return;
            Ambience dsp=new Ambience((int)System.nanoTime());
            Config last=config.get();dsp.configure(last.sound,last.volume,last.bass);
            short[] chunk=new short[960];
            // Prefill one 20 ms chunk so a start never begins with uninitialized data.
            dsp.render(chunk);
            int first=local.write(chunk,0,chunk.length,AudioTrack.WRITE_BLOCKING);
            if(first!=chunk.length)throw new IllegalStateException("audio prefill failed");
            if(!running)return;
            local.play();
            if(running)complete.started(this);
            boolean fadeStarted=false;
            while(running){
                if(fading&&!fadeStarted){dsp.fadeOut();fadeStarted=true;}
                Config next=config.get();
                if(next!=last&&!fadeStarted){last=next;dsp.configure(next.sound,next.volume,next.bass);}
                dsp.render(chunk);
                int wrote=0;
                while(running&&wrote<chunk.length){
                    int n=local.write(chunk,wrote,chunk.length-wrote,AudioTrack.WRITE_BLOCKING);
                    if(n<=0)throw new IllegalStateException("audio output interrupted");
                    wrote+=n;
                }
                if(fadeStarted&&dsp.silent())break;
            }
        }catch(RuntimeException ex){error=running;}
        finally{
            track=null;
            if(local!=null){
                try{local.pause();local.flush();}catch(IllegalStateException ignored){}
                local.release();
            }
            complete.finished(this,error);
        }
    }
}
