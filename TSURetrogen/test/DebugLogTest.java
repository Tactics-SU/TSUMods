package su.tactics.retrogen;

import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.*;
import net.minecraft.core.BlockPos;

/** Runs the real post-validation commit path with a controllable chunk and the real POSIX sink. */
public final class DebugLogTest {
    static final String H="dimension\tx\ty\tz\told_state\tnew_state\n", OLD="minecraft:deepslate[axis=y]", NEW="test:ore";
    static final BlockPos P=new BlockPos(-191,-57,321), Q=new BlockPos(-190,-51,320);
    static final String FIRST="minecraft:overworld\t-191\t-57\t321\t"+OLD+"\t"+NEW+"\n";
    static final String SECOND="minecraft:overworld\t-190\t-51\t320\t"+OLD+"\t"+NEW+"\n";
    static final DebugLog.Target T=new DebugLog.Target(UUID.randomUUID(),false), R=new DebugLog.Target(T.id(),true);
    static final Map<BlockPos,String> BOTH=new LinkedHashMap<>();
    static { BOTH.put(P,NEW); BOTH.put(Q,NEW); }
    static void check(boolean b) { if(!b) throw new AssertionError(); }
    interface Test { void run() throws IOException; }
    static String refused(Test test) throws IOException {
        try { test.run(); throw new AssertionError("expected refusal"); } catch(IOException expected) { return expected.toString(); }
    }
    static class Chunk implements Operations.WriteAccess<String> {
        final Map<BlockPos,String> world=new HashMap<>(); int sets,notified,described,runs; boolean rejectRecord; String fault="";
        public String read(BlockPos p) { return world.getOrDefault(p,OLD); }
        public String set(BlockPos p,String to) {
            sets++;
            if(p.equals(Q) && fault.equals("readback")) return OLD;
            world.put(p,to); return p.equals(Q) && fault.equals("return")?null:OLD;
        }
        public void changed(BlockPos p) { if(fault.equals("notify")) throw new IllegalStateException("notify failed"); notified++; }
        public String describe(String state) { described++; return state; }
        int apply(Path world,DebugLog.Target target,Map<BlockPos,String> changes) throws IOException {
            return Operations.applyValidated(world,target,Map.of(P,OLD,Q,OLD),changes,()->{ if(rejectRecord) throw new IOException("reservation refused"); runs++; },this);
        }
    }
    static Path log(Path world) { return world.resolve("tsuretrogen/debug/"+T.id()+".tsv"); }
    static void empty(Path dir) throws IOException { try(var children=Files.list(dir)) { check(children.findAny().isEmpty()); } }
    static void commits(Path world) throws Exception {
        Path f=log(world),dir=f.getParent(); Chunk c=new Chunk();
        check(c.apply(world,null,BOTH)==2 && c.described==0 && c.notified==2 && !Files.exists(dir));
        c=new Chunk(); check(c.apply(world,T,Map.of())==0 && c.runs==1 && !Files.exists(dir));
        var reject=new Chunk(); reject.rejectRecord=true;
        refused(()->reject.apply(world,T,BOTH)); check(reject.sets==0); empty(dir);
        var stale=new Chunk(); stale.world.put(P,"minecraft:air");
        check(refused(()->stale.apply(world,T,BOTH)).contains("confirmed=0")); check(stale.sets==0); empty(dir);
        for(String fault:List.of("readback","return","notify")) {
            Chunk partial=new Chunk(); partial.fault=fault;
            check(refused(()->partial.apply(world,T,BOTH)).contains("confirmed=1; reservation retained"));
            check(partial.runs==1 && partial.described==2 && Files.readString(f).equals(H+FIRST)); Files.delete(f);
        }
        check(new Chunk().apply(world,T,Map.of(P,NEW))==1);
        check(Files.getPosixFilePermissions(dir).equals(PosixFilePermissions.fromString("rwx------")) && Files.getPosixFilePermissions(f).equals(PosixFilePermissions.fromString("rw-------")));
        check(new Chunk().apply(world,R,Map.of(Q,NEW))==1 && Files.readString(f).equals(H+FIRST+SECOND));
        var replay=new Chunk(); check(replay.apply(world,R,Map.of())==0 && Files.readString(f).equals(H+FIRST+SECOND));
        // Confirmed prefixes cross many buffer boundaries, using one bounded writer per commit.
        try(var s=DebugLog.open(world,R)) { for(int i=0;i<1000;i++) s.row(-191,-57,321,OLD,NEW); }
        check(Files.readString(f).equals(H+FIRST+SECOND+FIRST.repeat(1000)));
    }
    static void unavailable(Path world,DebugLog.Target target) throws Exception {
        var c=new Chunk(); refused(()->c.apply(world,target,BOTH)); check(c.runs==0 && c.sets==0 && c.described==0);
    }
    static void attacks(Path world,Path scratch) throws Exception {
        Path f=log(world), d=f.getParent(),parent=d.getParent();
        Files.writeString(f,"torn",StandardOpenOption.APPEND); unavailable(world,T); Files.writeString(f,"not a TSV\n"); unavailable(world,T);
        Files.writeString(f,H+FIRST); Files.setPosixFilePermissions(f,PosixFilePermissions.fromString("rw-r-----")); unavailable(world,T);
        Files.setPosixFilePermissions(f,PosixFilePermissions.fromString("rw-------")); Files.createLink(scratch.resolve("alias"),f); unavailable(world,T); Files.delete(scratch.resolve("alias"));
        Files.delete(f); unavailable(world,R); Files.createDirectory(f); unavailable(world,T); Files.delete(f);
        Path other=Files.writeString(scratch.resolve("outside"),"unchanged"); Files.createSymbolicLink(f,other); unavailable(world,T); check(Files.readString(other).equals("unchanged")); Files.delete(f);
        Files.setPosixFilePermissions(d,PosixFilePermissions.fromString("rwxr-x---")); unavailable(world,T); Files.delete(d);
        Files.createSymbolicLink(d,scratch); unavailable(world,T); Files.delete(d);
        Files.delete(parent); Files.createSymbolicLink(parent,scratch); unavailable(world,T); Files.delete(parent); Files.createDirectory(parent);
        Path link=scratch.resolve("worldlink"); Files.createSymbolicLink(link,world); unavailable(link,T); check(!Files.exists(d));
        // Force a publish failure AFTER the actual write: fail promptly, leave private
        // staged evidence, do not notify or attempt the second position or claim success.
        final Chunk broken=new Chunk(){ @Override public String set(BlockPos p,String to) {
            try { Files.createDirectory(f); } catch(IOException e) { throw new AssertionError(e); }
            return super.set(p,to);
        }};
        check(refused(()->broken.apply(world,T,BOTH)).contains("confirmed=1; reservation retained"));
        check(broken.sets==1 && broken.notified==0 && Files.isDirectory(f));
        try(var ls=Files.list(d)) { var tmp=ls.filter(p->p.toString().endsWith(".tmp")).findFirst().orElseThrow(); check(Files.readString(tmp).equals(H+FIRST)); }
    }
    public static void main(String[] args) throws Exception {
        Path tmp=Files.createTempDirectory("debug-log-offline-"), world=Files.createDirectory(tmp.resolve("world")); Files.createDirectory(world.resolve("tsuretrogen"));
        try { commits(world); attacks(world,Files.createDirectory(tmp.resolve("scratch")));
            System.out.println("OK: real commit/audit path, zero/off/refused, confirmed prefixes (wrong old/readback/notify), append/flush, private modes, symlinks/hardlinks, missing/torn/publish failures");
        } finally { try(var paths=Files.walk(tmp)) { for(Path p:paths.sorted(Comparator.reverseOrder()).toList()) Files.delete(p); } }
    }
}
