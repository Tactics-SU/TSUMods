package su.tactics.retrogen;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;

import static java.nio.charset.StandardCharsets.UTF_8;
import static su.tactics.retrogen.LazyStoreTest.*;
import static su.tactics.retrogen.RetrogenApi.Status.*;

/** Offline API contract regressions. Real chunk events/protections are dedicated QA. */
public final class RetrogenApiTest {
    private static ResourceLocation id(String key) { return ResourceLocation.fromNamespaceAndPath("test",key); }

    private static void admission() {
        check(RetrogenApi.apply(null,null,0,0,null).status()==INVALID_TARGET);
        check(RetrogenApi.validCoordinate(-1874999) && RetrogenApi.validCoordinate(1874999));
        check(!RetrogenApi.validCoordinate(-1875000) && !RetrogenApi.validCoordinate(1875000));
        check(!RetrogenApi.restoreEnabled(null) && !RetrogenApi.restoreEnabled("TRUE") && !RetrogenApi.restoreEnabled(" true"));
        check(RetrogenApi.restoreEnabled("true"));
        var first = ResourceKey.create(Registries.DIMENSION,id("one"));
        var second = ResourceKey.create(Registries.DIMENSION,id("two"));
        var a = new ApiLimits.Key(first,75); var b = new ApiLimits.Key(second,75); var c = new ApiLimits.Key(first,76);
        var limits = new ApiLimits(); long start = Long.MAX_VALUE-100; int tick = Integer.MAX_VALUE-1;
        check(limits.admit(a,true,tick,start)==null);
        var cool = limits.admit(a,true,tick+10,start+101);
        check(cool.status()==COOLDOWN && cool.retryAfterMillis()==60_000 && cool.blocksChanged()==0);
        check(limits.admit(b,true,tick+9,start+101).status()==BUSY);
        check(limits.admit(b,true,tick+10,start+101)==null); // same coordinates, different dimension
        check(limits.admit(c,false,tick+20,start+102)==null);
        check(limits.admit(a,true,tick+30,start+ApiLimits.RESTORE_NANOS-1).retryAfterMillis()==1);
        check(limits.admit(a,true,tick+30,start+ApiLimits.RESTORE_NANOS)==null);
        check(new ApiLimits().admit(a,true,tick,start)==null); // server restart, no world-persistent cooldown
        var full = new ApiLimits();
        for (int i=0; i<4096; i++) check(full.admit(new ApiLimits.Key(first,i),true,i*10,1)==null);
        check(full.admit(new ApiLimits.Key(first,4096),true,40960,1).status()==LIMIT);
        check(full.admit(new ApiLimits.Key(first,0),true,40960,1).status()==COOLDOWN);
        check(full.admit(new ApiLimits.Key(first,4096),true,40960,1+ApiLimits.RESTORE_NANOS)==null);
    }

    private static void eligibility(Path dir) throws Exception {
        var applied=id("ore"); var skipped=id("skip"); var reserved=id("held"); var empty=id("empty"); var pending=id("fresh");
        var allowed=List.of(applied,skipped,reserved,empty,pending);
        var pos=new ChunkPos(-2,1);
        var policy="{\"allow\":[\"test:ore\"],\"reviewed\":[\"-2,1\"],\"excluded\":[]}".getBytes(UTF_8);
        check(Guard.parse(policy).hash().equals("5250f97a609ce019267f5b166a5ff3bd2ff594da218a243a7d971dd59d5e6461"));
        var body="tsuretrogen/v2 minecraft:overworld -2,1\nempty test:empty\nreserved test:held\napplied test:ore\nskipped_existing test:skip\n";
        var original=(hash(body.getBytes(UTF_8))+"\n"+body).getBytes(UTF_8); // ledger checksum includes its terminal LF
        var path=dir.resolve("ledger.-2.1.v1"); Files.write(path,original);
        var stored=GuardLedger.states(dir,pos);
        check(RetrogenApi.eligible(allowed,stored,false).equals(List.of(pending)));
        check(RetrogenApi.eligible(allowed,stored,true).equals(List.of(applied)));
        check(RetrogenApi.eligible(List.of(pending),stored,true).isEmpty());
        check(Arrays.equals(original, Files.readAllBytes(path)));
        check(Rules.presenceVeto(OreGroups.Mode.per_rule,false,true,false));
        check(!Rules.presenceVeto(OreGroups.Mode.per_rule,true,true,false));
        check(Rules.presenceVeto(OreGroups.Mode.skip_group_if_any,true,true,true));
        check(!Rules.presenceVeto(OreGroups.Mode.skip_group_if_any,true,true,false));
    }

    private static void savedExclusions(Path dir) throws Exception {
        var target=new ChunkPos(3,-2); var neighbor=new ChunkPos(3,-1);
        var manifestPath=dir.resolve("lazy-job.v1"); var progressPath=progress(dir);
        var s=new LazyStore(dir);
        check(LazyJob.apiJobGate(s,target)==LazyJob.ApiJobGate.OPEN);
        var frame=frame(neighbor.toLong(),7);
        var head=next(seed(4,0),frame);
        var original=manifest(prefix(4)+" paused 1 7 "+head+suffix(4,0));
        Files.write(manifestPath,original); Files.write(progressPath,frame);
        var paused=s.read(); s.recover(paused,k->true);
        check(LazyJob.apiJobGate(s,target)==LazyJob.ApiJobGate.OPEN);
        check(Arrays.equals(original,Files.readAllBytes(manifestPath)));
        var excluded=s.addExclusions(paused,new LongOpenHashSet(new long[]{target.toLong()}));
        var oldBytes=Files.readAllBytes(manifestPath);
        var other=new LazyStore(dir);
        check(LazyJob.apiJobGate(other,target)==LazyJob.ApiJobGate.EXCLUDED);
        check(LazyJob.apiJobGate(other,neighbor)==LazyJob.ApiJobGate.OPEN);
        check(Arrays.equals(oldBytes,Files.readAllBytes(manifestPath)) && Arrays.equals(frame,Files.readAllBytes(progressPath)));
        s.save(excluded.mode(true));
        check(LazyJob.apiJobGate(other,neighbor)==LazyJob.ApiJobGate.BUSY);
        s.save(excluded);
        var blob=dir.resolve("lazy-"+excluded.id()+".excluded-"+excluded.exclusions().digest()+".v1");
        Files.write(blob,new byte[0]);
        refused(()->LazyJob.apiJobGate(other,target)); // pinned exclusions must be revalidated too
        Files.writeString(manifestPath,"broken");
        refused(()->LazyJob.apiJobGate(other,neighbor));
    }

    private static final Object STONE=new Object(), ORE=new Object(), AIR=new Object();
    private static final BlockPos A=new BlockPos(0,0,0), B=new BlockPos(0,1,1);
    private static final class Writes implements RetrogenApi.Writer<Object> {
        final Map<BlockPos,Object> states=new HashMap<>(Map.of(A,STONE,B,STONE));
        BlockPos failOn;
        int updates;
        public boolean stillHost(BlockPos p,Object from) { return states.get(p)==from; }
        public Object read(BlockPos p) { return states.get(p); }
        public Object set(BlockPos p,Object to) {
            var from=states.put(p,to);
            if (p.equals(failOn)) throw new IllegalStateException("synthetic failure after the write");
            return from;
        }
        public void changed(BlockPos p) { updates++; }
    }

    private static void writes() {
        var from=Map.of(A,STONE,B,STONE);
        var to=new LinkedHashMap<BlockPos,Object>(); to.put(A,ORE); to.put(B,ORE);
        var rejects=new Writes(); rejects.states.put(A,AIR);
        check(RetrogenApi.write(from,to,rejects,()->{throw new AssertionError();}).status()==STALE);
        check(rejects.read(A)==AIR && rejects.read(B)==STONE && rejects.updates==0);
        var good=new Writes();
        var ok=RetrogenApi.write(from,to,good,()->{});
        check(ok.status()==APPLIED && ok.blocksChanged()==2 && good.updates==2);
        check(RetrogenApi.write(from,to,good,()->{}).status()==STALE); // no overlay or ore overwrite
        var bad=new Writes(); bad.failOn=B;
        var partial=RetrogenApi.write(from,to,bad,()->{throw new AssertionError();});
        check(partial.status()==INTERRUPTED && partial.blocksChanged()==1 && bad.read(B)==ORE && bad.updates==1);
        var failedFinish=RetrogenApi.write(from,to,new Writes(),()->{throw new IOException();});
        check(failedFinish.status()==INTERRUPTED && failedFinish.blocksChanged()==2);
        check(RetrogenApi.write(Map.of(),Map.of(),new Writes(),()->{}).status()==NO_CHANGES);
        try (var fence=MutationFence.tryEnter()) {
            check(fence!=null && MutationFence.held() && MutationFence.tryEnter()==null);
        }
        check(!MutationFence.held());
        var budget=new ApiLimits.ShapeBudget();
        for (int i=0;i<ApiLimits.MAX_CHANGES;i++) budget.output();
        try { budget.output(); throw new AssertionError(); } catch(ApiLimits.Exceeded expected) {}
        try { budget.spend(2_000_001); throw new AssertionError(); } catch(ApiLimits.Exceeded expected) {}
    }

    public static void main(String[] args) throws Exception {
        admission(); writes();
        Path dir=Files.createTempDirectory("retrogen-api-offline-");
        try { eligibility(dir); savedExclusions(dir); }
        finally { try (var paths=Files.walk(dir)) { for (var p:paths.sorted(Comparator.reverseOrder()).toList()) Files.delete(p); } }
        System.out.println("OK: API opt-in, coordinate/session limits, mode eligibility, group veto, unmodified legacy policy/ledger/job, saved exclusions, fence, and partial write results");
    }
}
