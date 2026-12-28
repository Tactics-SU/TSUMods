package su.tactics.retrogen;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.world.level.ChunkPos;

import java.nio.ByteBuffer;
import java.nio.file.*;
import java.util.*;

import static su.tactics.retrogen.LazyExclusions.Kind.*;
import static su.tactics.retrogen.LazyStoreTest.*;

public final class LazyExclusionsTest {
    private static void parser() {
        var r=LazyExclusions.parse(CHUNKS,"-65 -97,-64 -97, -65 -97, +1 0");
        check(r.selectors().equals(keys(ChunkPos.asLong(-65,-97),ChunkPos.asLong(-64,-97),1)));
        var regions=LazyExclusions.parse(REGIONS,"r.0.-4.mca r.1.-5.mca r.0.-4.mca");
        check(regions.selectors().equals(keys(ChunkPos.asLong(0,-4),ChunkPos.asLong(1,-5))));
        for(String bad:List.of("",",1 2","1 2,","1 2, ,3 4","1 2 -3 -4","1 2, -3","1 2, x 4","1 2, 1.5 4","1 2, -2147483649 0","1 2, r.0.-4.mca")) {
            try { LazyExclusions.parse(CHUNKS,bad); throw new AssertionError(bad); }
            catch(IllegalArgumentException ex) { check(ex.getMessage().contains("Invalid chunk pair ") && ex.getMessage().contains("X Z, X Z")); }
        }
        for(String bad:List.of("", "r.0.-4.mca, r.1.-5.mca", "r.0.-4.mca -65 -97", "../r.0.-4.mca","r.0.-2147483649.mca")) {
            try { LazyExclusions.parse(REGIONS,bad); throw new AssertionError(bad); }
            catch(IllegalArgumentException ex) { check(ex.getMessage().contains("Invalid region ") && ex.getMessage().contains("r.X.Z.mca")); }
        }
    }
    private static LongOpenHashSet keys(long... keys) { return new LongOpenHashSet(keys); }
    private static Path file(Path dir,LazyStore.Meta m) { return dir.resolve("lazy-"+m.id()+".excluded-"+m.exclusions().digest()+".v1"); }
    private static void store(Path dir) throws Exception {
        long done=-10, cut=77, cut2=-20, neighbor=88;
        var s=new LazyStore(dir);
        String pre="tsuretrogen/lazy-overworld/v4 "+ID+" "+INDEX+" "+POLICY+" 4 32", options=suffix(4,8);
        byte[] first=frame(done,14); String head=next(hash((pre+options).getBytes(java.nio.charset.StandardCharsets.US_ASCII)),first);
        byte[] original=manifest(pre+" paused 1 14 "+head+options);
        Path mf=dir.resolve("lazy-job.v1"), log=progress(dir);
        Files.write(mf,original); Files.write(log,first);
        var old=s.read(); var member=keys(done,cut,cut2,neighbor);
        check(s.recover(old,member::contains).equals(keys(done)) && old.excluded()==0 && old.remaining()==3);
        check(s.addExclusions(old,keys()).equals(old) && Arrays.equals(Files.readAllBytes(mf),original));
        var edited=s.addExclusions(old,keys(cut));
        check(edited.id().equals(ID) && edited.head().equals(head) && edited.done()==1 && edited.blocks()==14 && !edited.active() && edited.remaining()==2);
        check(Arrays.equals(first,Files.readAllBytes(log)) && !RestartMarker.of("minecraft:overworld",old).matches(edited));
        refused(()->s.addExclusions(old,keys(cut2))); refused(()->s.addExclusions(edited,keys(cut)));
        var paused=s.addExclusions(edited,keys(cut2));
        check(paused.excluded()==2 && paused.remaining()==1 && Arrays.equals(first,Files.readAllBytes(log)));
        var disk=file(dir,paused); byte[] pristine=Files.readAllBytes(disk);
        check(Arrays.equals(pristine,ByteBuffer.allocate(16).putLong(cut2).putLong(cut).array()));
        var restart=new LazyStore(dir);
        check(restart.read().equals(paused) && restart.recover(paused,member::contains).equals(keys(done)));
        var running=paused.mode(true); restart.save(running);
        refused(()->restart.append(running,cut,0)); check(Arrays.equals(first,Files.readAllBytes(log)));
        Path hidden=disk.resolveSibling("hidden"); Files.move(disk,hidden);
        refused(()->restart.verify(running)); refused(()->new LazyStore(dir).recover(running,member::contains));
        Files.createSymbolicLink(disk,hidden); refused(()->new LazyStore(dir).recover(running,member::contains)); Files.delete(disk);
        var corrupt=pristine.clone(); corrupt[4]^=1; Files.write(disk,corrupt);
        refused(()->new LazyStore(dir).recover(running,member::contains));
        Files.move(hidden,disk,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        refused(()->restart.verify(running)); // same bytes, changed generation after rename
        refused(()->restart.recover(running,k->k!=cut));
        check(restart.recover(running,member::contains).contains(done));
        var end=restart.append(running,neighbor,2);
        check(end.complete() && !end.active() && end.done()==2 && end.excluded()==2 && end.blocks()==16);
        check(Arrays.equals(Files.readAllBytes(log),ByteBuffer.allocate(24).put(first).put(frame(neighbor,2)).array()));
        check(restart.recover(end,member::contains).equals(keys(done,neighbor)));
        // Independent corruption case: a well-formed blob referring to a done coordinate must never activate.
        var wrong=new LazyExclusionFile(dir,"minecraft:overworld").write(ID,LazyExclusionFile.Snapshot.EMPTY,keys(done));
        var overlap=end.withExclusions(wrong.ref()); restart.save(overlap);
        refused(()->restart.recover(overlap,member::contains));
    }
    public static void main(String[] args) throws Exception {
        parser();
        Path tmp=Files.createTempDirectory("lazy-exclusions-offline-");
        try { store(tmp); }
        finally { try(var paths=Files.walk(tmp)) { for(var path:paths.sorted(Comparator.reverseOrder()).toList()) Files.delete(path); } }
        System.out.println("OK: strict chunk/region parsing, old v4 chain and UUID, saved exclusions, refusal on stale manifest, overlap, missing/symlink/corrupt blobs, and exact completion budget");
    }
}
