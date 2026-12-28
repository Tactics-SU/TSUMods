package su.tactics.retrogen;

import java.io.IOException;
import java.nio.file.Path;
import java.util.*;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;

/** Work has no live chunk references. Neither capture nor compute changes the ledger. */
final class Operations {
    static final class Stale extends IOException { Stale(String message) { super(message); } }
    record Work(String dimension,ChunkPos chunk,String filter,boolean force,SiteMode sites,String policy,Map<ResourceLocation,String> prior,Rules.Batch batch) {
        Work(ChunkPos chunk,String filter,boolean force,SiteMode sites,String policy,Map<ResourceLocation,String> prior,Rules.Batch batch) {
            this(DimensionScope.OVERWORLD,chunk,filter,force,sites,policy,prior,batch);
        }
        public boolean ignoreClaims() { return sites.ignoreClaims(); }
        Work(ChunkPos chunk,String filter,boolean force,boolean ignoreClaims,String policy,Map<ResourceLocation,String> prior,Rules.Batch batch) {
            this(chunk,filter,force,SiteMode.claimsOnly(ignoreClaims),policy,prior,batch);
        }
        Work(ChunkPos chunk,String filter,boolean force,String policy,Map<ResourceLocation,String> prior,Rules.Batch batch) {
            this(chunk,filter,force,false,policy,prior,batch);
        }
        Plan compute() { return new Plan(this,batch==null ? new Rules.Result(Map.of(),Map.of(),Map.of(),Map.of(),Map.of()) : batch.compute(force)); }
    }
    record Plan(Work work, Rules.Result result) {
        Map<BlockPos,BlockState> blocks() { return result.after(); }
        Map<ResourceLocation,String> transitions() {
            return Operations.transitions(result);
        }
    }
    static Map<ResourceLocation,String> transitions(Rules.Result result) {
        var out=new LinkedHashMap<ResourceLocation,String>();
        result.states().forEach((id,s)->{switch(s) {
            case "ready" -> out.put(id,"reserved"); case "skipped_existing", "empty" -> out.put(id,s);
        }}); return out;
    }
    static Work prepare(ServerLevel level,ChunkPos chunk,String filter,boolean force) throws Exception {
        return prepare(level,chunk,filter,force,false);
    }
    static Work prepare(ServerLevel level,ChunkPos chunk,String filter,boolean force,boolean ignoreClaims) throws Exception {
        return prepare(level,chunk,filter,force,SiteMode.claimsOnly(ignoreClaims));
    }
    static Work prepare(ServerLevel level,ChunkPos chunk,String filter,boolean force,SiteMode sites) throws Exception {
        if(force && filter==null) throw new IOException("Force needs one explicit allowed rule");
        var g=Guard.load(level,sites); g.check(chunk);
        var states=new LinkedHashMap<ResourceLocation,String>(); var eligible=new ArrayList<ResourceLocation>();
        var stored=g.states(chunk);
        for(var id:g.select(filter)) { var s=stored.getOrDefault(id,"pending"); states.put(id,s);
            if(s.equals("pending") || force && s.equals("skipped_existing")) eligible.add(id);
        }
        return new Work(DimensionScope.id(level),chunk,filter,force,sites,g.fingerprint(),Collections.unmodifiableMap(states),
                eligible.isEmpty()?null:Rules.capture(level,chunk,eligible,force ? Map.of() : g.groups(),g.hosts()));
    }
    static int commit(ServerLevel level,Work w,Plan plan,DebugLog.Target debug) throws Exception {
        if(!level.getServer().isSameThread()) throw new IOException("Retrogen commits require the server thread");
        try(var fence=MutationFence.tryEnter()) {
            if(fence==null) throw new IOException("Retrogen mutation already in progress");
            return commitFenced(level,w,plan,debug);
        }
    }
    private static int commitFenced(ServerLevel level,Work w,Plan plan,DebugLog.Target debug) throws Exception {
        if(plan.work!=w || !w.dimension.equals(DimensionScope.id(level))) throw new IOException("Snapshot or dimension mismatch");
        var current=prepare(level,w.chunk,w.filter,w.force,w.sites);
        if(!w.policy.equals(current.policy)) throw new IOException("Plan changed; preview again (policy)");
        if(!w.prior.equals(current.prior) || (w.batch==null)!=(current.batch==null) || w.batch!=null && !w.batch.equivalent(current.batch))
            throw new Stale("Plan changed; preview again");
        var g=Guard.load(level,w.sites); if(!w.policy.equals(g.fingerprint())) throw new IOException("Policy changed");
        var c=level.getChunkSource().getChunkNow(w.chunk.x,w.chunk.z);
        for(var e:plan.result.before().entrySet()) if(!new ChunkPos(e.getKey()).equals(w.chunk) || level.isOutsideBuildHeight(e.getKey()) || c.getBlockState(e.getKey())!=e.getValue() || !g.hosts().contains(e.getValue().getBlock()) || !HostPalette.inert(e.getValue())) throw new IOException("Stale or invalid host");
        if(!plan.result.before().keySet().equals(plan.blocks().keySet())) throw new IOException("Mismatched host positions");
        var trans=plan.transitions();
        if(!plan.blocks().isEmpty() && !trans.containsValue("reserved")) throw new IOException("No reservation for proposed changes");
        int confirmed=applyValidatedAt(DimensionScope.dir(level),w.dimension,debug,plan.result.before(),plan.blocks(),
                ()->{ if(!trans.isEmpty()) g.record(w.chunk,trans,w.force); }, new WriteAccess<BlockState>() {
                    public BlockState read(BlockPos p) { return c.getBlockState(p); }
                    public BlockState set(BlockPos p,BlockState to) { return c.setBlockState(p,to,false); }
                    public String describe(BlockState s) { return BlockStateParser.serialize(s); }
                    public void changed(BlockPos p) { level.getChunkSource().blockChanged(p); }
                });
        var finish=new LinkedHashMap<ResourceLocation,String>(); trans.forEach((id,s)->{ if(s.equals("reserved")) finish.put(id,"applied"); });
        if(!finish.isEmpty()) try { g.record(w.chunk,finish,false); }
        catch(IOException ex) { throw new IOException("Blocks confirmed="+confirmed+" but ledger finish failed; inspect ledger/backup, do not replay: "+ex,ex); }
        return confirmed;
    }
    @FunctionalInterface interface Reservation { void record() throws IOException; }
    interface WriteAccess<S> { S read(BlockPos p); S set(BlockPos p,S to); String describe(S state); void changed(BlockPos p); }
    static <S> int applyValidated(Path world,DebugLog.Target debug,Map<BlockPos,S> before,Map<BlockPos,S> after,Reservation reservation,WriteAccess<S> blocks) throws IOException {
        return applyValidatedAt(world.toAbsolutePath().normalize().resolve("tsuretrogen"),DimensionScope.OVERWORLD,debug,before,after,reservation,blocks);
    }
    private static <S> int applyValidatedAt(Path dir,String dimension,DebugLog.Target debug,Map<BlockPos,S> before,Map<BlockPos,S> after,Reservation reservation,WriteAccess<S> blocks) throws IOException {
        int confirmed=0;
        // prepare/check above require the server thread. Do not open the sink on
        // preview/zero. Reserve only after a writable private sink is available. Close and
        // force the confirmed prefix (including on ordinary exceptions) BEFORE marking applied.
        boolean reserved=false;
        try(var audit=debug==null || after.isEmpty()?null:DebugLog.openAt(dir,debug,dimension)) {
            reservation.record(); reserved=!after.isEmpty();
            for(var e:after.entrySet()) {
                var p=e.getKey(); var from=before.get(p); var to=e.getValue();
                if(blocks.read(p)!=from || from==to) throw new IOException("Host changed");
                var old=blocks.set(p,to); var actual=blocks.read(p);
                if(old!=from || actual!=to) throw new IOException("Block mutation not confirmed");
                confirmed++;
                if(audit!=null) audit.row(p.getX(),p.getY(),p.getZ(),blocks.describe(old),blocks.describe(actual));
                blocks.changed(p);
            }
        } catch(Exception ex) {
            if(!reserved) throw ex;
            throw new IOException("Interrupted apply; confirmed="+confirmed+"; reservation retained; inspect world/ledger and any private debug log: "+ex+
                    (ex.getSuppressed().length==0?"":"; close failure: "+ex.getSuppressed()[0]),ex);
        }
        return confirmed;
    }
}
