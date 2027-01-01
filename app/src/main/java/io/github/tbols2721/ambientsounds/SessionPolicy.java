package io.github.tbols2721.ambientsounds;

/** Pure, main-thread-only identity and timer policy; no Android or mutable clock dependency. */
final class SessionPolicy {
    static final class FocusSession {
        final boolean duckAllowed;
        private FocusSession(boolean duckAllowed){this.duckAllowed=duckAllowed;}
    }
    private FocusSession current;
    private long deadline;
    FocusSession begin(boolean duckAllowed,long now,int minutes){
        current=new FocusSession(duckAllowed);
        setTimer(now,minutes);
        return current;
    }
    boolean isCurrent(FocusSession token){return token!=null&&current==token;}
    void invalidate(){current=null;deadline=0;}
    void clearTimer(){deadline=0;}
    void setTimer(long now,int minutes){
        if(now<0)throw new IllegalArgumentException("elapsed time");
        if(minutes==0){deadline=0;return;}
        if(minutes!=15&&minutes!=30&&minutes!=60&&minutes!=120)throw new IllegalArgumentException("minutes");
        deadline=Math.addExact(now,minutes*60_000L);
    }
    boolean hasTimer(){return deadline!=0;}
    long remaining(long now){return deadline==0?0:Math.max(0,deadline-now);}
    boolean expired(long now){return deadline!=0&&now>=deadline;}
}
