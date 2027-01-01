package su.tactics.colonyloading;

import java.util.*;
import static su.tactics.colonyloading.Policy.*;

public final class PolicyTest {
    static final UUID OWNER = new UUID(0,1), OFFICER = new UUID(0,2);
    static final class World implements Backend {
        final Set<Long> held = new HashSet<>(), minecolonies = new HashSet<>(), ticking = new HashSet<>();
        final Set<Long> expiring = new HashSet<>();
        boolean requireReplacement = true;
        public boolean nativeTicket(long p) { return minecolonies.contains(p); }
        public void finishHandoff(long p) {
            if (!expiring.remove(p) || minecolonies.contains(p)) throw new AssertionError("wrong ticket "+p);
            if (requireReplacement && !held.contains(p)) throw new AssertionError("hole before replacement "+p);
        }
        public boolean ready(long p) { return ticking.contains(p); }
        public void add(long p) {
            if (minecolonies.contains(p) || !held.add(p)) throw new AssertionError("duplicate "+p);
        }
        public void remove(long p) { if (!held.remove(p)) throw new AssertionError("foreign "+p); }
    }
    static Lease create(int n) {
        Lease l = new Lease(new World());
        l.territory = new LinkedHashSet<>();
        for (long i=0; i<n; i++) l.territory.add(3*i-7);
        l.present(0,1200,Set.of(OWNER), OWNER::equals);
        return l;
    }
    static void eligibility() {
        for (Role role : Role.values()) {
            assert accepts("owner",role) == (role == Role.OWNER);
            assert accepts("officer",role) == (role == Role.OWNER || role == Role.OFFICER);
            assert accepts("friend",role) == (role != Role.OTHER);
            assert !accepts("unknown", role);
        }
        Lease l = create(1);
        assert !l.present(1,1200,Set.of(),OWNER::equals); // not admitted
        l.admitted = true;
        assert l.present(2,1200,Set.of(OWNER,OFFICER), x->true);
        assert l.present(3,1200,Set.of(OFFICER), x->true) && l.online == 1;
        assert l.present(4,1200,Set.of(), x->true);
        assert l.present(1203,1200,Set.of(), x->true);
        assert !l.present(1204,1200,Set.of(), x->true);
        assert l.present(1205,1200,Set.of(OWNER), OWNER::equals);
        assert l.present(1206,1200,Set.of(), OWNER::equals);
        assert l.present(1210,1200,Set.of(OWNER), OWNER::equals);
        assert l.present(2410,1200,Set.of(), OWNER::equals);
        assert !l.present(2411,1200,Set.of(), x->false); // revoked during grace
        assert !l.present(2412,1200,Set.of(OWNER), x->false);
        assert !l.present(2413,0,Set.of(), x->true);
    }
    static void scale() {
        for (int n : new int[]{300,600,1001}) {
            Lease l = create(n);
            Policy q = new Policy(); q.request(l); q.allocate(0,0,true);
            int ticks=0;
            while (l.owned.size()<n) {
                int added = q.tick(8);
                assert added>0 && added<=8;
                ticks++;
            }
            assert ticks == (n+7)/8;
            l.measure(); assert l.covered==n && l.ready==0 && l.status==Status.LOADING;
            World w = (World)l.backend;
            w.ticking.addAll(l.territory); l.measure(); assert l.status==Status.ACTIVE;
            q.cancel(l,Status.OFF,"deleted"); assert w.held.isEmpty() && q.tick(8)==0;
            System.out.printf("policy %d chunks: %d issuance ticks (simulation)%n",n,ticks);
        }
    }
    static void quotas() {
        Policy q = new Policy(); Lease a=create(5),b=create(6),c=create(2);
        for (var l : List.of(a,b,c)) q.request(l);
        q.allocate(0,10,true); assert a.admitted && !b.admitted && !c.admitted;
        q.cancel(a,Status.OFF,"disabled"); q.allocate(0,10,false);
        assert b.admitted && c.admitted;
        assert q.tick(1)==1 && b.owned.size()==1;
        q.allocate(0,10,true); assert q.tick(1)==1 && c.owned.size()==1;
        b.territory.add(33L); q.allocate(6,10,true);
        assert !b.admitted && b.owned.isEmpty() && b.pending.isEmpty() && c.admitted;
        q.allocate(0,4,true); assert !b.admitted && c.admitted;
        q.cancel(c,Status.OFF,"removed"); assert q.tick(8)==0;
    }
    static void nativeCoverage() {
        Lease l=create(4); World w=(World)l.backend; Policy q=new Policy();
        w.minecolonies.add(-7L); q.request(l); q.allocate(0,0,true);
        assert q.tick(8)==3 && !l.owned.contains(-7L);
        w.minecolonies.add(-4L); w.minecolonies.remove(-7L);
        l.territory.remove(2L); l.territory.add(100L);
        q.allocate(0,0,true); assert q.tick(8)==2;
        assert w.held.equals(Set.of(-7L,-1L,100L));
        q.cancel(l,Status.OFF,"shutdown"); assert w.held.isEmpty() && w.minecolonies.equals(Set.of(-4L));
    }
    static void expire(Lease l, Policy q, int count) {
        World w = (World)l.backend;
        l.territory.stream().limit(count).forEach(w.minecolonies::add);
        w.ticking.addAll(l.territory);
        q.request(l); q.allocate(0,0,true); q.tick(1000); l.measure();
        assert l.status == Status.ACTIVE;
        for (long pos : w.minecolonies) {
            assert l.beginHandoff(pos);
            w.expiring.add(pos);
        }
        w.minecolonies.clear();
        q.allocate(0,0,true);
    }
    static void handoffs() {
        var q = new Policy(); var l = create(36); var w = (World)l.backend;
        assert !l.beginHandoff(-7L);
        expire(l,q,13);
        assert q.tick(8)==8;
        l.measure();
        assert l.status==Status.ACTIVE && l.ready==36 && l.covered==36;
        assert w.held.size()==31 && w.expiring.size()==5 && l.handoffs.equals(w.expiring);
        long reclaimed = w.expiring.iterator().next();
        w.expiring.remove(reclaimed); w.minecolonies.add(reclaimed); l.nativeAdded(reclaimed);
        assert q.tick(8)==4 && w.expiring.isEmpty() && w.held.size()==35;
        q.cancel(l, Status.OFF, "manual");
        assert w.held.isEmpty() && w.minecolonies.equals(Set.of(reclaimed));

        var a = create(13); var b = create(13);
        expire(a,q,13);
        q.request(b); q.allocate(0,0,true);
        assert q.tick(8)==8 && b.owned.size()==4 && a.owned.size()==4;
        World first = (World)a.backend;
        first.requireReplacement=false;
        long lost = a.handoffs.iterator().next();
        a.territory.remove(lost); q.allocate(0,0,true);
        assert !first.expiring.contains(lost) && !a.pending.contains(lost);
        q.cancel(a,Status.OFF,"deleted");
        assert first.expiring.isEmpty() && first.held.isEmpty() && a.handoffs.isEmpty();
        assert q.tick(20)==9 && b.owned.size()==13;
        System.out.println("PASS: gapless handoff, re-registration, loss, release, shared budget");
    }
    public static void main(String[] args) {
        if (!PolicyTest.class.desiredAssertionStatus()) throw new IllegalStateException("Use -ea");
        eligibility(); scale(); quotas(); nativeCoverage(); handoffs();
        System.out.println("PASS: roles, logout/revoke, issuance, FIFO, fair rotation, ownership and release");
    }
}
