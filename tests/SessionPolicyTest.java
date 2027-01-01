package io.github.tbols2721.ambientsounds;

public final class SessionPolicyTest {
    private static void check(boolean value,String label){if(!value)throw new AssertionError(label);}
    public static void main(String[] args){
        SessionPolicy p=new SessionPolicy();
        SessionPolicy.FocusSession a=p.begin(false,100,15);
        check(p.isCurrent(a)&&!a.duckAllowed,"session preference frozen");
        check(p.remaining(100)==900000,"15 minute monotonic timer");
        check(!p.expired(900099)&&p.expired(900100),"exact timer boundary");
        check(p.remaining(9_000_000)==0,"elapsed expiry clamp");
        p.clearTimer();
        check(!p.hasTimer()&&!p.expired(Long.MAX_VALUE)&&p.isCurrent(a),"stop fade keeps actual focus identity");
        p.invalidate();
        check(!p.isCurrent(a)&&!p.isCurrent(null),"abandoned focus ignored");
        SessionPolicy.FocusSession b=p.begin(true,1000,0);
        check(p.isCurrent(b)&&b.duckAllowed&&!p.isCurrent(a),"new play has independent token and preference");
        p.setTimer(2000,30);
        check(p.remaining(2000)==1_800_000&&p.isCurrent(b)&&b.duckAllowed,"timer changes do not modify focus policy");
        boolean rejected=false;try{p.setTimer(0,1);}catch(IllegalArgumentException e){rejected=true;}
        check(rejected,"invalid timer rejected");
        rejected=false;try{p.setTimer(Long.MAX_VALUE-1,15);}catch(ArithmeticException e){rejected=true;}
        check(rejected,"timer overflow rejected");
        p.invalidate();check(!p.isCurrent(b),"late callbacks cannot match");
        System.out.println("Focus generation and timer policy acceptance passed");
    }
}
