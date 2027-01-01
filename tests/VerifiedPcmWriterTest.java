package io.github.tbols2721.ambientsounds;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.util.HexFormat;

/** Exact same PCM length/hash writer used on both Android decoder paths; pure synthetic fixture. */
public final class VerifiedPcmWriterTest {
    interface Exercise { void run(VerifiedPcmWriter writer) throws Exception; }
    private static void check(boolean condition,String message){if(!condition)throw new AssertionError(message);}
    private static final byte[] PCM={1,2,3,4,5,6,7,8,9,10,11,12};
    private static String hash(byte[] bytes)throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }
    private static void exercise(Exercise action,boolean shouldPass,VerifiedPcmWriter.Check guard)throws Exception{
        Path p=Files.createTempFile("synthetic-pcm",".part");
        try(FileChannel f=FileChannel.open(p,StandardOpenOption.WRITE)){
            VerifiedPcmWriter writer=new VerifiedPcmWriter(f,PCM.length,hash(PCM),guard);
            try{action.run(writer);check(shouldPass,"invalid PCM accepted");check(java.util.Arrays.equals(Files.readAllBytes(p),PCM),"exact output bytes");}
            catch(IOException e){check(!shouldPass,"valid PCM rejected: "+e.getMessage());}
        }finally{Files.delete(p);}
    }
    public static void main(String[] args)throws Exception{
        exercise(w->{
            ByteBuffer first=ByteBuffer.allocateDirect(8);
            first.put(new byte[]{99,99,99,99,1,2,3,4}).flip();first.position(4);
            w.append(first);check(w.remaining()==8,"frame alignment/remaining");
            w.append(ByteBuffer.wrap(PCM,4,8).slice().asReadOnlyBuffer());
            w.verifyComplete();
        },true,()->{});
        exercise(w->{w.append(ByteBuffer.wrap(PCM,0,8));w.verifyComplete();},false,()->{});
        exercise(w->{w.append(ByteBuffer.allocate(16));},false,()->{});
        exercise(w->{w.append(ByteBuffer.allocate(3));},false,()->{});
        exercise(w->{w.append(ByteBuffer.allocate(0));},false,()->{});
        exercise(w->{byte[] altered=PCM.clone();altered[3]^=1;w.append(ByteBuffer.wrap(altered));w.verifyComplete();},false,()->{});
        exercise(w->{w.append(ByteBuffer.wrap(PCM));w.verifyComplete();w.append(ByteBuffer.allocate(4));},false,()->{});
        exercise(w->{w.append(ByteBuffer.wrap(PCM));w.verifyComplete();},false,()->{throw new IOException("cancelled");});
        System.out.println("Shared decoded PCM writer: exact bytes accepted; short, overlong, misaligned, empty, changed, post-finish and cancelled rejected");
    }
}
