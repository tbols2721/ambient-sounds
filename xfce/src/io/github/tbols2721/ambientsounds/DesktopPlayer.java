package io.github.tbols2721.ambientsounds;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** Short-lived child of the external Xfce panel plugin; never a daemon. */
public final class DesktopPlayer {
    private static final Path ASSETS = Path.of("/usr/share/ambient-sounds-xfce/audio");
    private final AtomicBoolean stop = new AtomicBoolean();
    private final AtomicBoolean failed = new AtomicBoolean();
    private volatile double volume, bass;
    private volatile Process decoder, player, monitor;
    private volatile boolean finished;
    DesktopPlayer(double volume,double bass) { this.volume=volume; this.bass=bass; }
    static Ambience.Sound exactSound(String id) { return Ambience.Sound.valueOf(id); }
    static double level(String text,int maximum) {
        if (!text.matches("[0-9]{1,3}")) throw new IllegalArgumentException("invalid level");
        int n=Integer.parseInt(text);
        if(n<0 || n>maximum) throw new IllegalArgumentException("invalid level");
        return n;
    }
    private static void status(String value) { System.out.println(value); System.out.flush(); }
    private static ProcessBuilder command(String... argv) {
        ProcessBuilder p=new ProcessBuilder(argv);
        p.redirectError(ProcessBuilder.Redirect.DISCARD);
        p.environment().put("LC_ALL","C");
        return p;
    }
    private static void terminate(Process p) {
        if(p==null)return;
        p.destroy();
        try { if(!p.waitFor(500,TimeUnit.MILLISECONDS)) p.destroyForcibly(); }
        catch(InterruptedException ignored){p.destroyForcibly();Thread.currentThread().interrupt();}
    }
    private void cleanup() { terminate(decoder);terminate(player);terminate(monitor); }
    private static String hash(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }
    private static String hashFile(Path p,int expected) throws Exception {
        if(!Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS) || Files.size(p)!=expected)
            throw new IOException("asset size");
        MessageDigest digest=MessageDigest.getInstance("SHA-256");int seen=0;
        try(InputStream in=Files.newInputStream(p,LinkOption.NOFOLLOW_LINKS)){
            byte[] b=new byte[16384];int n;
            while((n=in.read(b))!=-1){seen+=n;if(seen>expected)throw new IOException("asset length");digest.update(b,0,n);}
        }
        if(seen!=expected)throw new IOException("asset length");
        return HexFormat.of().formatHex(digest.digest());
    }
    Ambience.Source prepare(Ambience.Sound sound,Path dir,long seed) throws Exception {
        if(stop.get()) throw new IOException("stopped");
        if(!sound.recorded()){
            Ambience.Source s=Ambience.procedural(sound,seed);
            if(s instanceof RailSource rail)rail.warm(stop::get);
            return s;
        }
        RecordingSpec spec=RecordingSpec.forSound(sound);
        Path file=dir.resolve(spec.filename+".flac");
        if(!hashFile(file,spec.assetBytes).equals(spec.assetHash))throw new IOException("asset hash");
        decoder=command("/usr/bin/ffmpeg","-nostdin","-v","error","-protocol_whitelist","file,pipe",
            "-f","flac","-i",file.toString(),"-map","0:a:0","-ac","2","-ar","48000",
            "-c:a","pcm_s16le","-f","s16le","pipe:1").start();
        final Process active=decoder;
        Thread deadline=new Thread(()->{try{if(!active.waitFor(30,TimeUnit.SECONDS))terminate(active);}
            catch(InterruptedException ignored){Thread.currentThread().interrupt();}},"decoder deadline");
        deadline.setDaemon(true);deadline.start();
        try(InputStream in=active.getInputStream()){
            byte[] pcm=new byte[spec.pcmBytes];int n=0;
            while(n<pcm.length){if(stop.get())throw new IOException("stopped");int got=in.read(pcm,n,Math.min(16384,pcm.length-n));if(got<0)break;n+=got;}
            if(n!=pcm.length || in.read()!=-1 || !active.waitFor(2,TimeUnit.SECONDS) || active.exitValue()!=0 ||
                    !hash(pcm).equals(spec.pcmHash))throw new IOException("decoder integrity");
            return new PcmLoop(sound,ByteBuffer.wrap(pcm),spec.pcmBytes);
        }finally{terminate(active);decoder=null;}
    }
    // The C plugin passes only the actual account's fixed local unix-socket address.
    static String localServer(String uid) {
        if(!uid.matches("[0-9]{1,10}"))throw new IllegalArgumentException("invalid uid");
        return "unix:/run/user/"+uid+"/pulse/native";
    }
    private String sink(String server) throws Exception {
        Process p=command("/usr/bin/pactl","--server="+server,"get-default-sink").start();
        try{
            if(!p.waitFor(3,TimeUnit.SECONDS)||p.exitValue()!=0)throw new IOException("no default output");
            byte[] b=p.getInputStream().readNBytes(256);
            String result=new String(b,StandardCharsets.US_ASCII).strip();
            if(b.length==256 || !result.matches("[a-zA-Z0-9_.:-]{1,200}"))throw new IOException("invalid output");
            return result;
        }finally{terminate(p);}
    }
    private void routeWatch(String server) throws Exception {
        monitor=command("/usr/bin/pactl","--server="+server,"subscribe").start();
        final Process active=monitor;
        Thread thread=new Thread(()->{
            try(InputStream in=active.getInputStream()){
                String line;
                while((line=readLine(in,512))!=null){
                    // Stop conservatively on any output removal or server default-output change.
                    if(line.startsWith("Event 'remove' on sink #") || line.startsWith("Event 'change' on server")){
                        if(!finished)failed.set(true);stop.set(true);terminate(player);return;
                    }
                }
            }catch(Exception ignored){}
            if(!finished && !stop.get()){failed.set(true);stop.set(true);terminate(player);}
        },"output monitor");
        thread.setDaemon(true);thread.start();
    }
    static String readLine(InputStream in,int cap)throws IOException{
        ByteArrayOutputStream b=new ByteArrayOutputStream();
        for(int c;(c=in.read())!=-1;){
            if(c=='\n')return b.toString(StandardCharsets.US_ASCII);
            if(c<32 || c>126 || b.size()>=cap)throw new IOException("invalid command");
            b.write(c);
        }
        if(b.size()!=0)throw new IOException("partial command");
        return null;
    }
    private void controls(){
        Thread t=new Thread(()->{
            try{
                String line;
                while((line=readLine(System.in,32))!=null){
                    if(line.equals("STOP")){stop.set(true);terminate(decoder);return;}
                    String[] f=line.split(" ",-1);
                    if(f.length!=2)throw new IOException("command");
                    switch(f[0]){
                        case "VOLUME" -> volume=level(f[1],100)/100.0;
                        case "BASS" -> bass=level(f[1],40)/10.0;
                        default -> throw new IOException("command");
                    }
                }
            }catch(Exception invalid){failed.set(true);}
            // Parent closed its private pipe or sent malformed input. Do not orphan playback.
            stop.set(true);terminate(decoder);terminate(player);terminate(monitor);
        },"panel control");
        t.setDaemon(true);t.start();
    }
    private void render(Ambience.Sound sound,String server) throws Exception {
        Ambience.Source s=prepare(sound,ASSETS,new SecureRandom().nextLong());
        if(stop.get())return;
        routeWatch(server);
        String device=sink(server);
        if(stop.get())return;
        player=command("/usr/bin/paplay","--server="+server,"--device="+device,"--raw","--format=s16le",
                "--rate=48000","--channels=2","--client-name=Ambient Sounds","--stream-name="+sound.label,
                "--latency-msec=80","--process-time-msec=20").start();
        Ambience mixer=new Ambience(s);short[] frames=new short[960*2];byte[] out=new byte[frames.length*2];
        boolean fading=false,announced=false;int written=0;
        try(OutputStream stream=player.getOutputStream()){
            while(player.isAlive()){
                if(stop.get()&&!fading){mixer.fadeOut();fading=true;}
                if(!fading)mixer.configure(volume,bass);
                mixer.render(frames);
                for(int i=0;i<frames.length;i++){out[i*2]=(byte)frames[i];out[i*2+1]=(byte)(frames[i]>>>8);}
                stream.write(out);
                if(!announced && !stop.get() && ++written>=5 && player.isAlive()){status("PLAYING");announced=true;}
                if(fading&&mixer.silent())break;
            }
            if(!stop.get())throw new IOException("output closed");
        }finally{finished=true;cleanup();}
    }
    public static void main(String[] args){
        DesktopPlayer session=null;
        try{
            if(args.length!=4)throw new IllegalArgumentException("arguments");
            Ambience.Sound sound=exactSound(args[0]);
            String server=localServer(args[3]);
            session=new DesktopPlayer(level(args[1],100)/100.0,level(args[2],40)/10.0);
            final DesktopPlayer owner=session;Runtime.getRuntime().addShutdownHook(new Thread(owner::cleanup));
            session.controls();
            session.render(sound,server);
            if(session.failed.get()) {status("ERROR");System.exit(1);}
            status("STOPPED");
        }catch(Exception failure){
            if(session!=null){session.finished=true;session.cleanup();}
            if(session!=null && session.stop.get() && !session.failed.get())status("STOPPED");
            else {status("ERROR");System.exit(1);}
        }
    }
}
