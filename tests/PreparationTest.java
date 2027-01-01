package io.github.tbols2721.ambientsounds;
import java.io.IOException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Pure synthetic asynchronous tests. No real Android asset or host data. */
public final class PreparationTest {
    private static void check(boolean value,String label){if(!value)throw new AssertionError(label);}
    private static SourcePreparation.Result await(SourcePreparation loader,Ambience.Sound sound,long generation) throws InterruptedException {
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(3);
        SourcePreparation.Result r;
        while((r=loader.take(sound,generation))==null){
            if(System.nanoTime()-deadline>=0)throw new AssertionError("preparation timeout");
            Thread.sleep(5);
        }
        return r;
    }
    public static void main(String[] args) throws Exception {
        CountDownLatch first=new CountDownLatch(1), cleaned=new CountDownLatch(1);
        AtomicInteger calls=new AtomicInteger();
        SourcePreparation loader=new SourcePreparation((sound,cancelled)->{
            calls.incrementAndGet();
            if(sound==Ambience.Sound.AIRCRAFT){
                first.countDown();
                long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(2);
                while(!cancelled.getAsBoolean()&&System.nanoTime()-deadline<0)Thread.yield();
                if(!cancelled.getAsBoolean())throw new AssertionError("stale prepare not cancelled");
                throw new IOException("cancelled");
            }
            if(sound==Ambience.Sound.AIRCRAFT_A320)throw new IOException("synthetic invalid asset");
            if(sound==Ambience.Sound.PINK)return Ambience.procedural(Ambience.Sound.WHITE,123);
            return Ambience.procedural(sound,123);
        },cleaned::countDown);
        try {
            loader.request(Ambience.Sound.AIRCRAFT,1);
            check(first.await(2,TimeUnit.SECONDS),"first request started");
            loader.request(Ambience.Sound.WHITE,2);
            SourcePreparation.Result r=await(loader,Ambience.Sound.WHITE,2);
            check(!r.failed&&r.source.sound()==Ambience.Sound.WHITE,"latest request wins");
            check(loader.take(Ambience.Sound.AIRCRAFT,1)==null,"stale failure not published");
            loader.request(Ambience.Sound.WHITE,2);
            Thread.sleep(30);
            check(calls.get()==2,"same selection does not prepare twice");
            loader.request(Ambience.Sound.AIRCRAFT_A320,3);
            r=await(loader,Ambience.Sound.AIRCRAFT_A320,3);
            check(r.failed&&r.source==null,"no silent recorded fallback");
            loader.request(Ambience.Sound.PINK,4);
            r=await(loader,Ambience.Sound.PINK,4);
            check(r.failed&&r.source==null,"mismatched prepared source rejected");
            loader.cancel();
            loader.request(Ambience.Sound.BROWN,5);
            r=await(loader,Ambience.Sound.BROWN,5);
            check(!r.failed&&r.source.sound()==Ambience.Sound.BROWN,"recover after error");
        } finally {loader.close();}
        check(cleaned.await(2,TimeUnit.SECONDS),"worker cleanup");
        System.out.println("Preparation generation/cancellation/failure acceptance passed");
    }
}
