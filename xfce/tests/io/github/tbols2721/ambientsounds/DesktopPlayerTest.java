package io.github.tbols2721.ambientsounds;
import java.io.*;
import java.nio.file.Path;
import java.util.Arrays;
public final class DesktopPlayerTest {
    private static void check(boolean ok){if(!ok)throw new AssertionError();}
    private static void rejects(Runnable r){try{r.run();throw new AssertionError();}catch(IllegalArgumentException expected){}}
    public static void main(String[] args)throws Exception{
        check(args.length==1);
        for(String id:new String[]{"AIRCRAFT","AIRCRAFT_A320","TRAIN","TRAIN_SMOOTH","WHITE","PINK","BROWN"}){
            Ambience.Sound sound=DesktopPlayer.exactSound(id);
            DesktopPlayer player=new DesktopPlayer(0.35,2.5);
            Ambience mixer=new Ambience(player.prepare(sound,Path.of(args[0]),12345));
            mixer.configure(0.35,2.5);
            short[] frame=new short[1920];long energy=0;
            for(int i=0;i<50;i++){mixer.render(frame);for(short x:frame){check(Math.abs((int)x)<28500);energy+=(long)x*x;}}
            check(energy>0);mixer.fadeOut();
            for(int i=0;i<100&&!mixer.silent();i++)mixer.render(frame);
            check(mixer.silent());
        }
        for(String invalid:new String[]{"","foo","../AIRCRAFT","aircraft","TRAIN\n","-1","101","0.5","NaN","9999"})rejects(()->DesktopPlayer.exactSound(invalid));
        for(String invalid:new String[]{"-1","101","0.5","NaN","9999"," 2","12\n"})rejects(()->DesktopPlayer.level(invalid,100));
        check(DesktopPlayer.level("0",100)==0 && DesktopPlayer.level("100",100)==100);
        rejects(()->DesktopPlayer.localServer("../other"));rejects(()->DesktopPlayer.localServer("tcp:host"));
        check(DesktopPlayer.localServer("1000").equals("unix:/run/user/1000/pulse/native"));
        check(DesktopPlayer.readLine(new ByteArrayInputStream("STOP\n".getBytes()),32).equals("STOP"));
        for(byte[] bad:new byte[][]{"STOP".getBytes(),new byte[]{0,10},new byte[64]}){
            try{DesktopPlayer.readLine(new ByteArrayInputStream(bad),32);throw new AssertionError();}
            catch(IOException expected){}
        }
        try{new DesktopPlayer(.35,0).prepare(Ambience.Sound.AIRCRAFT,Path.of("/nonexistent-ambient-assets"),1);throw new AssertionError();}
        catch(IOException expected){}
        System.out.println("Seven exact source preparations, bounded DSP gain/fade and strict command/asset checks passed");
    }
}
