package su.tactics.retrogen;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.io.IOException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.function.Predicate;
import java.util.*;
import java.util.concurrent.*;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;

/** Only a one-use checkpoint from a flushed normal stop authorizes startup resume.
 * A new approved start supersedes a paused job, not its per-rule ledger.
 * Protection refusals are not durable completions. Revisit them on reload/explicit resume;
 * do not loop over protected, unloaded or otherwise ineligible coordinates every tick. */
public final class LazyJob {
    private static final org.slf4j.Logger LOG=org.slf4j.LoggerFactory.getLogger("tsuretrogen.lazy");
    private static final Map<MinecraftServer,Map<ServerLevel,LazyJob>> JOBS=new IdentityHashMap<>();
    private record Startup(RestartMarker marker,String failure) {}
    private record Shutdown(LazyJob job, LazyStore.Meta paused, RestartMarker marker) {}
    private static final Map<MinecraftServer,Startup> STARTUP=new IdentityHashMap<>();
    private static final Map<MinecraftServer,Shutdown> SHUTDOWN=new IdentityHashMap<>();
    private static final Set<MinecraftServer> STOPPING=Collections.newSetFromMap(new IdentityHashMap<>());
    private static synchronized LazyJob job(ServerLevel level) {
        return JOBS.computeIfAbsent(level.getServer(),s->new IdentityHashMap<>()).computeIfAbsent(level,LazyJob::new);
    }
    public static void loaded(ServerLevel level,ChunkPos chunk) { job(level).residents.loaded(chunk.toLong()); }
    public static void unloaded(ServerLevel level,ChunkPos chunk) { job(level).residents.unloaded(chunk.toLong()); }
    public static void tick(ServerLevel level) { job(level).step(level); }
    static synchronized void opening(MinecraftServer server) {
        // The world is still locked and no level or tick can have begun. Consume before
        // opening it so a failed boot cannot retry this authorization on a later boot.
        try { STARTUP.put(server,new Startup(RestartMarker.take(DimensionScope.root(server)),null)); }
        catch(IOException ex) { STARTUP.put(server,new Startup(null,ex.getMessage())); }
    }
    static synchronized void started(MinecraftServer server) {
        var startup=STARTUP.remove(server);
        if(startup==null || startup.marker()==null && startup.failure()==null) return;
        var token=startup.marker();
        LazyJob target=job(server.overworld());
        try {
            if(startup.failure()!=null) throw new IOException(startup.failure());
            ServerLevel level=null;
            for(var l:server.getAllLevels()) if(DimensionScope.id(l).equals(token.dimension())) { level=l; break; }
            if(level==null) throw new IOException("Saved dimension is not loaded: "+token.dimension());
            target=job(level);
            DimensionScope.checkedDir(level); checkActivation(level,target);
            var m=target.store.read();
            if(!token.matches(m)) throw new IOException("Saved checkpoint no longer matches the paused job");
            target.resume(level,m);
            target.note="automatically resumed after clean stop";
            LOG.info("Retrogen job {} automatically resumed in {} at {}/{}",m.id(),target.dimension,m.done(),m.scope());
        } catch(Exception ex) {
            target.note="automatic resume refused: "+ex.getMessage();
            LOG.warn("{}",target.note);
        }
    }
    static void stopping(MinecraftServer server) {
        List<LazyJob> worlds;
        synchronized(LazyJob.class) {
            STOPPING.add(server);
            var registered=JOBS.get(server);
            worlds=registered==null?List.of():List.copyOf(registered.values());
        }
        var running=worlds.stream().filter(j->j.source!=null).toList();
        for(var j:worlds) j.suspend("server stopping");
        if(running.size()!=1) return;
        var j=running.getFirst();
        try {
            var m=j.meta;
            if(m==null || m.active() || m.complete()) return;
            DimensionScope.checkedDir(DimensionScope.root(server),j.dimension);
            j.store.verify(m);
            // NeoForge fires ServerStopped even when vanilla shutdown's save threw.
            // Require our own flush after fencing writes, before allowing a late token.
            if(!server.saveEverything(true,true,true)) throw new IOException("Minecraft did not confirm the shutdown save");
            j.store.verify(m);
            var token=new Shutdown(j,m,RestartMarker.of(j.dimension,m));
            synchronized(LazyJob.class) { SHUTDOWN.put(server,token); }
        } catch(Exception ex) { LOG.warn("Retrogen remains paused; could not checkpoint for restart: {}",ex.toString()); }
    }
    public static synchronized void stop(MinecraftServer server) {
        var worlds=JOBS.remove(server);
        if(worlds!=null) for(var j:worlds.values()) { j.suspend("server stopped"); j.pool.shutdownNow(); }
        STARTUP.remove(server); STOPPING.remove(server);
        var checkpoint=SHUTDOWN.remove(server);
        if(checkpoint!=null) {
            var root=DimensionScope.root(server);
            // Vanilla releases its session lock before ServerStopped. Do not publish
            // a checkpoint into a world a different process already opened.
            try(var lock=net.minecraft.util.DirectoryLock.create(root)) {
                DimensionScope.checkedDir(root,checkpoint.job().dimension);
                checkpoint.job().store.verify(checkpoint.paused());
                checkpoint.marker().write(root);
            } catch(Exception ex) { LOG.warn("Retrogen remains paused; could not arm restart: {}",ex.toString()); }
        }
    }
    // Read-only API admission. Consult the current durable manifest even if the job is
    // paused, complete, not activated since startup, or covers a different set of chunks.
    static synchronized boolean apiJobBusy(MinecraftServer server) {
        if(STOPPING.contains(server)) return true;
        var worlds=JOBS.get(server);
        return worlds!=null && worlds.values().stream().anyMatch(j->j.source!=null || j.flight!=null);
    }
    static synchronized boolean diagnosticActive(ServerLevel level) {
        var worlds=JOBS.get(level.getServer());
        var controller=worlds==null?null:worlds.get(level);
        return controller!=null && controller.source!=null;
    }
    enum ApiJobGate { OPEN, BUSY, EXCLUDED }
    static ApiJobGate apiJobGate(ServerLevel level,ChunkPos chunk) throws IOException {
        if(apiJobBusy(level.getServer())) return ApiJobGate.BUSY;
        DimensionScope.checkedDir(level);
        return apiJobGate(job(level).store,chunk);
    }
    static ApiJobGate apiJobGate(LazyStore store,ChunkPos chunk) throws IOException {
        var saved=store.read();
        if(saved==null) return ApiJobGate.OPEN;
        if(saved.active()) return ApiJobGate.BUSY;
        return store.exclusions(saved).contains(chunk.toLong()) ? ApiJobGate.EXCLUDED : ApiJobGate.OPEN;
    }
    private static synchronized void checkActivation(ServerLevel level,LazyJob own) throws IOException {
        if(MutationFence.held()) throw new IOException("Retrogen mutation already in progress");
        if(STOPPING.contains(level.getServer())) throw new IOException("Server is stopping");
        for(var other:JOBS.get(level.getServer()).values()) if(other!=own) {
            if(other.source!=null) throw new IOException("Job in "+other.dimension+" is active; pause it first");
            if(other.flight!=null && !other.flight.future.isDone()) throw new IOException("Previous computation in "+other.dimension+" still draining; try again");
        }
    }
    static void register(ArgumentBuilder<CommandSourceStack,?> root,SiteCapabilities capabilities,boolean explicit) {
        var all=Commands.literal("all"); var area=Commands.literal("area");
        all.then(options(Commands.literal("preview"),Selection.ALL,SiteMode.NONE,false,capabilities,explicit));
        var exclude=Commands.literal("exclude");
        for(var kind:LazyExclusions.Kind.values()) {
            var preview=Commands.literal("preview").executes(c->exclude(c,kind,"",explicit));
            preview.then(Commands.argument("list",StringArgumentType.greedyString()).executes(c->exclude(c,kind,StringArgumentType.getString(c,"list"),explicit)));
            exclude.then(Commands.literal(kind.name().toLowerCase(Locale.ROOT)).then(preview));
        }
        exclude.then(Commands.literal("apply").then(Commands.argument("token",StringArgumentType.word()).executes(c->exclude(c,null,StringArgumentType.getString(c,"token"),explicit))));
        all.then(exclude);
        root.then(options(Commands.literal("snapshot"),Selection.ALL,SiteMode.NONE,false,capabilities,explicit));
        var radius=Commands.argument("radiusChunks",IntegerArgumentType.integer(0,AreaScope.MAX_RADIUS));
        area.then(Commands.argument("blockX",Retrogen.blockCoordinate()).then(Commands.argument("blockZ",Retrogen.blockCoordinate())
                .then(options(radius,Selection.RADIUS,SiteMode.NONE,false,capabilities,explicit))));
        area.then(Commands.literal("corners").then(Commands.argument("x1",Retrogen.blockCoordinate())
                .then(Commands.argument("z1",Retrogen.blockCoordinate()).then(Commands.argument("x2",Retrogen.blockCoordinate())
                .then(options(Commands.argument("z2",Retrogen.blockCoordinate()),Selection.CORNERS,SiteMode.NONE,false,capabilities,explicit))))));
        for(var node:List.of(all,area)) {
            var local=node==area?Selection.RADIUS:Selection.ALL; // either area form shares one job lifecycle
            for(String op:List.of("pause","resume","status","statusDetailed")) node.then(Commands.literal(op).executes(c->command(c,op,local,SiteMode.NONE,false,explicit)));
            node.then(Commands.literal("start").then(Commands.argument("plan",StringArgumentType.word()).executes(c->command(c,"start",local,SiteMode.NONE,false,explicit))));
            root.then(node); // inherits the operator restriction
        }
    }
    private enum Selection { ALL,RADIUS,CORNERS }
    private static <T extends ArgumentBuilder<CommandSourceStack,T>> T options(T node,Selection area,SiteMode sites,boolean debug,SiteCapabilities capabilities,boolean explicit) {
        node.executes(c->command(c,"preview",area,sites,debug,explicit));
        if (!debug) node.then(options(Commands.literal(PreviewOptions.DEBUG),area,sites,true,capabilities,explicit));
        for(var flag:capabilities.flags()) if(capabilities.canAdd(sites,flag)) node.then(options(Commands.literal(flag.token),area,capabilities.add(sites,flag),debug,capabilities,explicit));
        if(!capabilities.equals(SiteCapabilities.ALL)) node.then(Commands.argument("unrecognized_option",StringArgumentType.greedyString()).executes(c->{
            String token=StringArgumentType.getString(c,"unrecognized_option").split("\\s+",2)[0];
            var flag=SiteMode.Flag.find(token);
            String reason="Unexpected or repeated preview option: "+token;
            if(flag!=null && !capabilities.supports(flag)) {
                try { capabilities.add(sites,flag); } catch(IllegalArgumentException e) { reason=e.getMessage(); }
            }
            c.getSource().sendFailure(Component.literal(reason)); return 0;
        }));
        return node;
    }
    private static int coord(CommandContext<CommandSourceStack> c,String name) { return IntegerArgumentType.getInteger(c,name); }
    private static int command(CommandContext<CommandSourceStack> c,String op,Selection selection,SiteMode previewSites,boolean debug,boolean explicit) {
        var src=c.getSource();
        try {
            var l=Retrogen.level(c,explicit);
            DimensionScope.checkedDir(l);
            var j=job(l);
            String prefix=Retrogen.commandPrefix(src,l,explicit);
            if(op.equals("start") || op.equals("resume")) { j.exclusionPreview=null; checkActivation(l,j); }
            String message=switch(op) {
                case "preview" -> {
                    j.approval=null;
                    if(selection==Selection.ALL) yield j.preview(l,previewSites,debug,prefix);
                    AreaScope.Bounds bounds=selection==Selection.CORNERS?new AreaScope.Corners(coord(c,"x1"),coord(c,"z1"),coord(c,"x2"),coord(c,"z2"))
                            :new AreaScope.Radius(coord(c,"blockX"),coord(c,"blockZ"),coord(c,"radiusChunks"));
                    yield j.previewArea(l,bounds,previewSites,debug,prefix);
                }
                case "start" -> j.start(l,StringArgumentType.getString(c,"plan"),selection!=Selection.ALL); case "resume" -> j.resume(l,selection!=Selection.ALL,prefix);
                case "pause" -> j.pause(); case "status" -> j.status(false); case "statusDetailed" -> j.status(true); default -> throw new AssertionError(op);
            };
            src.sendSuccess(()->Component.literal(message),false); return 1;
        } catch(Exception ex) {
            if(op.equals("status") && !(ex instanceof com.mojang.brigadier.exceptions.CommandSyntaxException)) {
                src.sendFailure(Component.literal("Retrogen status unavailable: cannot verify saved state; inspect statusDetailed privately"));
                return 0;
            }
            String mode=op.equals("preview") && CommandMessages.verbose()?" ("+describeSites(previewSites)+" debug="+debug+")":"";
            src.sendFailure(Component.literal("Lazy retrogen refused: "+CommandMessages.reason(ex)+mode)); return 0;
        }
    }

    private static int exclude(CommandContext<CommandSourceStack> c,LazyExclusions.Kind kind,String input,boolean explicit) {
        var src=c.getSource();
        try {
            var level=Retrogen.level(c,explicit); DimensionScope.checkedDir(level);
            if(!level.getServer().isSameThread()) throw new IOException("Exclusion requires the server thread");
            var j=job(level);
            String result=kind==null?j.applyExclusions(input):j.previewExclusions(level,kind,input,Retrogen.commandPrefix(src,level,explicit));
            src.sendSuccess(()->Component.literal(result),false); return 1;
        } catch(Exception ex) {
            src.sendFailure(Component.literal("Job exclusion refused: "+CommandMessages.reason(ex))); return 0;
        }
    }

    private static String describeSites(SiteMode mode) { return SiteCapabilities.installed().describe(mode,false); }
    private static String describe(LazyStore.Meta m) { return m.describe(SiteCapabilities.installed()); }

    private record Source(Predicate<ChunkPos> members, Guard guard, String digest, LazyPin pin, OldIndex old, int scope, boolean matureAtRead,String summary,String details) {
        boolean eligible(long key) { var p=new ChunkPos(key); return members.test(p) && guard.inScope(p); }
        void check() throws IOException { if(pin==null) guard.verifyCurrent(); else pin.check(); }
    }
    private record Preview(UUID id,String digest,String policy,int scope,LazyLimits limits,SiteMode sites,boolean debug,AreaScope area) {}
    private record ExclusionPreview(UUID token,LazyStore.Meta paused,LazyPin pin,LazyExclusions.Counts counts) {}
    private record Waiting(LazyResidents.Visit visit,long retryAt,int tries) {}
    private record Result(Operations.Plan plan,long nanos) {}
    private record Flight(long epoch,LazyResidents.Visit visit,Operations.Work work,Future<Result> future) {}
    private static final class Meter {
        long last, peak, sum, n;
        void add(long t) { last=t; peak=Math.max(peak,t); sum+=t; n++; }
        public String toString() { return String.format(Locale.ROOT,"%.2f/%.2f/%.2f",last/1e6,n==0?0:sum/1e6/n,peak/1e6); }
    }
    private final Path dir;
    private final String dimension;
    private final LazyStore store;
    private final LazyResidents residents=new LazyResidents();
    private final LinkedHashMap<Long,Waiting> queue=new LinkedHashMap<>();
    // Hard cap: do not cancel the Future on pause. A cancelled Future can report done
    // while its compute still runs. Drain/discard before submitting ANY replacement.
    private final ThreadPoolExecutor pool=new ThreadPoolExecutor(0,1,30,TimeUnit.SECONDS,new ArrayBlockingQueue<>(1),r->{
        Thread t=new Thread(r,"tsuretrogen-lazy-compute"); t.setDaemon(true); t.setPriority(Thread.NORM_PRIORITY-1); return t;
    });
    private Preview approval;
    private ExclusionPreview exclusionPreview;
    private Source source;
    private LazyExclusionFile.Snapshot excluded;
    private LazyStore.Meta meta;
    private LazyLimits limits;
    private LongOpenHashSet done;
    private Flight flight;
    private boolean sealed;
    private long epoch,cursor,ticks,nextStage,backoffUntil,scanned,denied,cancelled,backoffs,overruns,notFull;
    private String note="";
    private final Meter capture=new Meter(),compute=new Meter(),commit=new Meter(),controller=new Meter();
    private LazyJob(ServerLevel level) { dimension=DimensionScope.id(level); dir=DimensionScope.dir(level); store=new LazyStore(dir,dimension); }

    /** Complete index/scope scans only on preview/start/resume, never in chunk hooks. */
    private Source inspect(ServerLevel level,SiteMode sites) throws IOException {
        var pin=LazyPin.read(dir); boolean mature=pin.mature(); var old=OldIndex.load(level); var guard=Guard.load(level,sites);
        if(guard.select(null).isEmpty()) throw new IOException("No allowed rules");
        int n=old.countInScope(guard); pin.check();
        if(!pin.digest().equals(old.fingerprint())) throw new IOException("Historical index digest changed");
        return new Source(old::contains,guard,old.fingerprint(),pin,old,n,mature,"eligible="+n+" of "+old.size()+" snapshot chunks; "+old.description(),"All existing at snapshot: historical="+old.size()+" eligible="+n+" (snapshot FULL AND reviewed minus exclusions; live protections still apply) "+old.description()+" index="+old.fingerprint());
    }
    private Source areaSource(ServerLevel level,AreaScope area,Guard guard,String summary,String detail) throws IOException {
        if(guard.select(null).isEmpty()) throw new IOException("No allowed rules");
        guard.verifyCurrent();
        return new Source(area::contains,guard,area.digest(level.getSeed(),dimension),null,null,area.size(),true,summary,detail);
    }
    private String previewArea(ServerLevel level,AreaScope.Bounds bounds,SiteMode sites,boolean debug,String prefix) throws IOException {
        var g=Guard.load(level,sites);
        if(!level.getServer().isSameThread()) throw new IOException("Area preview requires the server thread");
        var scan=AreaScope.freeze(bounds,p->{
            var c=level.getChunkSource().getChunkNow(p.x,p.z);
            return c!=null && c.getFullStatus().isOrAfter(FullChunkStatus.FULL);
        },g::inScope,g::check);
        String refusal=scan.firstRefusal()==null?"":"; refused="+(scan.reviewedFull()-scan.scope().size())+" ("+scan.firstRefusal()+")";
        var s=areaSource(level,scan.scope(),g,"frozenMembers="+scan.scope().size()+" loaded, approved chunks of "+bounds.count()+" in area"+refusal,"Dimension "+dimension+", resident FULL at preview ONLY; later arrivals never added; no historical age proof. "+scan.describe());
        return approve(s,scan.scope(),sites,debug,prefix);
    }
    private String preview(ServerLevel level,SiteMode sites,boolean debug,String prefix) throws IOException {
        try { return approve(inspect(level,sites),null,sites,debug,prefix); }
        catch(NoSuchFileException missing) {
            if(!dir.resolve("old-index.bin").toString().equals(missing.getFile())) throw missing;
            throw new IOException("No old-index.bin; stop the server, then run: python3 tools/index_chunks.py --stopped-world /path/to/world --timing current"+
                    (DimensionScope.OVERWORLD.equals(dimension)?"":" --dimension "+dimension)+". This records FULL chunks now, not their age. Restart and preview again.",missing);
        }
    }
    private String approve(Source s,AreaScope area,SiteMode sites,boolean debug,String prefix) {
        var lim=LazyLimits.read();
        String detail=CommandMessages.verbose()?describeSites(sites)+" debug="+debug+" dimension="+dimension+" "+s.details+" rules="+s.guard.select(null)+" policy="+s.guard.fingerprint()+" "+lim
                :"Preview — "+dimension+": "+s.summary+"; rules="+s.guard.select(null)+SiteCapabilities.installed().warnings(sites)+(debug?"; replacement log on":"");
        if(s.scope==0) return detail+"; nothing to start";
        var id=UUID.randomUUID(); approval=new Preview(id,s.digest,s.guard.fingerprint(),s.scope,lim,sites,debug,area);
        return "plan="+id+" "+detail+"; confirm: "+prefix+(area==null?"all":"area")+" start "+id;
    }
    private String start(ServerLevel level,String id,boolean area) throws IOException {
        Preview p=approval; approval=null;
        if(source!=null) throw new IOException("Job active; pause before replacing it");
        if(p==null || !p.id.toString().equals(id) || (p.area!=null)!=area) throw new IOException("Unknown/expired preview for this scope; preview again");
        var prior=store.read(); // don't overwrite malformed metadata or a broken exclusion reference
        if(prior!=null) store.exclusions(prior);
        var lim=LazyLimits.read(); var s=area?areaSource(level,p.area,Guard.load(level,p.sites),"",""):inspect(level,p.sites);
        if(!p.digest.equals(s.digest) || !p.policy.equals(s.guard.fingerprint()) || p.scope!=s.scope || !lim.equals(p.limits))
            throw new IOException("Approval inputs changed; preview again");
        var m=area?store.createArea(p.id,p.area,level.getSeed(),p.policy,lim.maxChanges(),p.sites,p.debug)
                :store.create(p.id,p.digest,p.policy,p.scope,lim.maxChanges(),p.sites,p.debug);
        activate(m,s,lim,new LongOpenHashSet(),LazyExclusionFile.Snapshot.EMPTY);
        return outcome("Started",m,"active",true," eligible="+m.scope()+" "+describe(m)+"; no chunks will be requested. A clean restart can resume this job.");
    }
    private String resume(ServerLevel level,boolean area,String prefix) throws IOException {
        if(source!=null) throw new IOException("Job is already active");
        var m=store.read(); if(m==null) throw new IOException("No job to resume");
        if((m.area()!=null)!=area) throw new IOException("Wrong job scope; use "+prefix+(m.area()==null?"all":"area")+" resume");
        return resume(level,m);
    }
    private String resume(ServerLevel level,LazyStore.Meta m) throws IOException {
        var lim=LazyLimits.read(); var s=approvedSource(level,m);
        var recovered=store.recover(m,s::eligible); var savedExclusions=store.exclusions(m);
        s.check(); store.verify(m);
        if(m.complete()) return outcome("Already complete",m,"complete",false," "+describe(m));
        m=m.mode(true); store.save(m); activate(m,s,lim,recovered,savedExclusions);
        return outcome("Resumed",m,"active",true," done="+m.done()+"/"+m.scope()+" "+describe(m));
    }
    private Source approvedSource(ServerLevel level,LazyStore.Meta m) throws IOException {
        var s=m.area()!=null?areaSource(level,m.area(),Guard.load(level,m.sites()),"",""):inspect(level,m.sites());
        if(!m.index().equals(s.digest) || !m.policy().equals(s.guard.fingerprint()) || m.scope()!=s.scope)
            throw new IOException("Job membership or policy no longer approved; use a new preview/start");
        return s;
    }
    private LazyStore.Meta pausedForExclusion() throws IOException {
        if(MutationFence.held()) throw new IOException("Retrogen mutation already in progress");
        if(source!=null) throw new IOException("Job active; use all pause first");
        var m=store.read();
        if(m==null || m.area()!=null) throw new IOException("No historical all job in "+dimension);
        if(m.active()) throw new IOException("Job not durably paused; use all pause first");
        if(m.complete()) throw new IOException("Job already complete");
        if(flight!=null) throw new IOException("Wait for statusDetailed to show queue=0 and inFlight=0");
        return m;
    }
    private String previewExclusions(ServerLevel level,LazyExclusions.Kind kind,String input,String prefix) throws IOException {
        exclusionPreview=null; // even a rejected replacement preview invalidates the previous token
        var request=LazyExclusions.parse(kind,input);
        var m=pausedForExclusion(); var s=approvedSource(level,m);
        var processed=store.recover(m,s::eligible); var prior=store.exclusions(m);
        var counts=request.count(s.old,s::eligible,processed::contains,prior::contains);
        s.check(); store.verify(m);
        String message="Exclusion preview — "+dimension+" job="+m.id()+"; "+counts.describe()+
                " (approved scope only); done="+m.done()+"/"+m.scope()+"; remaining="+m.remaining()+" -> "+(m.remaining()-counts.added().size());
        if(counts.added().isEmpty()) return message+"; nothing to apply";
        var token=UUID.randomUUID(); exclusionPreview=new ExclusionPreview(token,m,s.pin,counts);
        return message+"; confirm: "+prefix+"all exclude apply "+token;
    }
    private String applyExclusions(String token) throws IOException {
        var p=exclusionPreview;
        if(p==null || !p.token.toString().equals(token)) throw new IOException("Unknown or expired exclusion token for "+dimension+"; preview again");
        exclusionPreview=null;
        var m=pausedForExclusion();
        if(!m.equals(p.paused)) throw new IOException("Paused job changed since preview; preview again");
        p.pin.check();
        meta=store.addExclusions(m,p.counts.added());
        note="operator exclusion";
        return "Excluded — "+dimension+" job="+meta.id()+"; "+p.counts.describe()+"; excludedTotal="+meta.excluded()+
                "; done="+meta.done()+"/"+meta.scope()+"; remaining="+meta.remaining()+
                (meta.complete()?"; complete (no work remains)":"; job stays paused");
    }
    private void activate(LazyStore.Meta m,Source s,LazyLimits lim,LongOpenHashSet visited,LazyExclusionFile.Snapshot excluded) {
        epoch++; cursor=0; nextStage=ticks+1; backoffUntil=0; queue.clear(); approval=null; exclusionPreview=null; note="";
        meta=m; source=s; limits=lim.approvedCap(m.cap()); done=visited; this.excluded=excluded; sealed=s.matureAtRead;
    }
    private void deactivate() {
        epoch++; source=null; done=null; excluded=null; queue.clear(); approval=null; exclusionPreview=null;
    }
    private void suspend(String reason) {
        boolean wasActive=source!=null; deactivate(); note=reason;
        if(wasActive) {
            try { store.verify(meta); var paused=meta.mode(false); store.save(paused); meta=paused; }
            catch(Exception e) { LOG.warn("Job is paused in memory; could not durably mark it paused: {}",e.toString()); }
        }
    }
    private String pause() throws IOException {
        deactivate(); var m=store.read(); if(m==null) throw new IOException("No lazy job");
        store.exclusions(m);
        meta=m.mode(false); if(m.active()) store.save(meta); note="operator pause";
        return outcome("Paused",m,m.complete()?"complete":"paused",false," "+describe(m)+"; queued/stale results cannot commit");
    }
    private String outcome(String action,LazyStore.Meta m,String state,boolean writing,String detail) {
        if(CommandMessages.verbose()) return action+" lazy job="+m.id()+detail+" dimension="+dimension;
        return action+": "+CommandMessages.progress(state,dimension,m.done(),m.scope(),m.excluded())+(writing?SiteCapabilities.installed().warnings(m.sites()):"");
    }
    private String status(boolean detailed) throws IOException {
        var m=source==null?store.read():meta;
        if(m!=null) store.exclusions(m);
        String state=m==null?"idle":source!=null?"active":m.complete()?"complete":"paused";
        if(!detailed) return CommandMessages.compactStatus(state,dimension,m==null?0:m.done(),m==null?0:m.scope(),m==null?0:m.excluded(),m!=null && m.active());
        return "state="+state+(m==null?"":" job="+m.id()+" recorded="+(m.active()?"active":"paused")+" done="+m.done()+"/"+m.scope()+
                " blocks="+m.blocks()+" approvedMaxChanges="+m.cap()+(m.area()==null?" index=":" areaDigest=")+m.index()+" policy="+m.policy()+
                " excluded="+m.excluded()+" remaining="+m.remaining())+" "+(m==null?"debug=n/a":describe(m))+
                (approval==null?"":" pendingPreview("+(approval.area==null?"historical":"frozenArea "+approval.area.bounds().describe())+" eligible="+approval.scope+" "+describeSites(approval.sites)+" debug="+approval.debug+" plan="+approval.id+")")+" resident="+residents.size()+" queue="+queue.size()+
                " inFlight="+(flight==null?0:1)+" scanned="+scanned+" refused="+denied+" notFull="+notFull+" cancelled="+cancelled+
                " backoffs="+backoffs+" waitTicks="+Math.max(0,backoffUntil-ticks)+" overruns="+overruns+
                " ms(last/mean/max) capture="+capture+" compute="+compute+" commit="+commit+" controller="+controller+
                " "+(limits!=null?limits:LazyLimits.read())+(note.isEmpty()?"":" last="+note)+"; settings: -Dtsuretrogen.lazy.<key>=<integer>; auto-resume requires a clean shutdown checkpoint; dimension="+dimension;
    }
    private void step(ServerLevel level) {
        if(MutationFence.held()) return;
        ticks++;
        if(flight!=null && (flight.epoch!=epoch || !residents.current(flight.visit)) && flight.future.isDone()) {
            cancelled++; flight=null; // no get(), no commit, drop even an exceptional result
        }
        if(source==null || ticks<backoffUntil) return;
        if(source.pin!=null && !source.pin.mature()) { backoffUntil=ticks+10; return; }
        if(level.getServer().getAverageTickTimeNanos()>limits.maxMspt()*1_000_000L) {
            backoffs++; backoffUntil=ticks+limits.backoffTicks(); return;
        }
        long begin=System.nanoTime(), budget=limits.budgetMicros()*1000L;
        try {
            fill(begin,budget);
            if(ticks<nextStage || System.nanoTime()-begin>=budget) return;
            if(flight!=null) {
                if(flight.future.isDone()) {
                    var f=flight; flight=null; nextStage=ticks+limits.intervalTicks();
                    if(f.epoch!=epoch || !residents.current(f.visit)) { cancelled++; return; }
                    var r=f.future.get(); compute.add(r.nanos); finish(level,f,r);
                }
            } else if(!queue.isEmpty()) {
                var w=queue.pollFirstEntry().getValue();
                if(w.retryAt>ticks) queue.put(w.visit.key(),w); else if(residents.current(w.visit)) begin(level,w); else cancelled++;
            }
        } catch(Exception ex) {
            // Never silently consume a failed commit. Operations owns durable reservation
            // and partial-write recovery. Do not overwrite a possibly newer disk manifest.
            LOG.warn("Lazy retrogen job {} paused: {}",meta.id(),ex.toString()); suspend("paused on error: "+ex);
        } finally {
            long elapsed=System.nanoTime()-begin; controller.add(elapsed);
            // An indivisible snapshot/atomic commit cannot be preempted mid-mutation.
            // This is a soft clock budget plus a hard one-stage/one-plan/change-count cap.
            if(elapsed>budget) { overruns++; backoffUntil=ticks+limits.backoffTicks(); }
        }
    }
    private void fill(long begin,long budget) {
        for(int i=0;i<limits.scanPerTick() && queue.size()<limits.queue() && System.nanoTime()-begin<budget;i++) {
            var v=residents.after(cursor); if(v==null) break;
            cursor=v.epoch(); scanned++;
            if(!done.contains(v.key()) && !excluded.contains(v.key()) && source.eligible(v.key())) queue.put(v.key(),new Waiting(v,ticks,0));
        }
    }
    private boolean liveAllowed(ChunkPos p) {
        try { source.guard.check(p); return true; }
        catch(IOException refused) { denied++; note=p+": "+refused.getMessage(); return false; }
    }
    private void begin(ServerLevel level,Waiting w) throws Exception {
        if(excluded.contains(w.visit.key()) || done.contains(w.visit.key())) return;
        var p=new ChunkPos(w.visit.key());
        var chunk=level.getChunkSource().getChunkNow(p.x,p.z);
        if(chunk==null || !chunk.getFullStatus().isOrAfter(FullChunkStatus.FULL)) {
            // Load event can precede promotion to FULL. Retry finitely, never request it.
            if(w.tries<4) queue.put(w.visit.key(),new Waiting(w.visit,ticks+(10L<<w.tries),w.tries+1)); else notFull++;
            return;
        }
        nextStage=ticks+limits.intervalTicks(); long t=System.nanoTime();
        try {
            source.check();
            if(meta.exclusions()!=null) store.verify(meta);
            if(!liveAllowed(p)) return;
            var work=Operations.prepare(level,p,null,false,meta.sites());
            if(!meta.policy().equals(work.policy())) throw new IOException("Capture policy no longer approved");
            LazyPin toSeal=sealed?null:source.pin; long seed=level.getSeed(); String policy=meta.policy(); String target=dimension;
            // Only detached Work, file pin and scalar inputs -- no server, chunk, guard or controller capture.
            var future=pool.submit(()->calculate(work,toSeal,seed,policy,target));
            flight=new Flight(epoch,w.visit,work,future);
        } finally { capture.add(System.nanoTime()-t); }
    }
    private static Result calculate(Operations.Work work,LazyPin pin,long seed,String policy,String dimension) throws Exception {
        long t=System.nanoTime(); if(pin!=null) pin.seal(seed,policy,dimension);
        var plan=work.compute(); return new Result(plan,System.nanoTime()-t);
    }
    private void finish(ServerLevel level,Flight f,Result r) throws Exception {
        long t=System.nanoTime();
        try {
            var p=new ChunkPos(f.visit.key());
            if(!source.eligible(f.visit.key()) || excluded.contains(f.visit.key()) || done.contains(f.visit.key()) || done.size()!=meta.done() || meta.complete())
                throw new IOException("Job membership/progress budget no longer valid");
            // Operations.commit must reject any different plan BEFORE mutation; it may
            // not silently recompute and apply a larger or a partial replacement plan.
            for(var e:r.plan.result().states().entrySet()) if(e.getValue().startsWith("unsupported:"))
                throw new IOException("Unresolved rule " + e.getKey() + " at " + p + ": " + e.getValue() + "; no completion recorded");
            int expected=r.plan.blocks().size();
            if(expected>limits.maxChanges()) throw new IOException("Chunk "+p+" needs "+expected+" changes; maxChanges="+limits.maxChanges());
            store.verify(meta);
            int changed;
            synchronized(residents) {
                if(!residents.current(f.visit)) { cancelled++; return; }
                source.check(); // approved scope/policy still current immediately before commit
                if(!liveAllowed(p)) return; // protection changed while computing: not a completion
                if(meta.exclusions()!=null) store.verify(meta);
                sealed=true;
                try { changed=Operations.commit(level,f.work,r.plan,meta.debug()?new DebugLog.Target(meta.id(),meta.blocks()>0):null); }
                catch(Operations.Stale visitChanged) { denied++; note=p+": "+visitChanged.getMessage(); return; }
                if(changed!=expected) throw new IOException("Unexpected commit count at "+p+"; inspect durable rule ledger");
                if(f.epoch!=epoch || !residents.current(f.visit)) { cancelled++; return; }
                // Even a fully processed chunk has a progress write but no rule-ledger write.
                // Authorize completion independently of whether this plan changed any blocks.
                store.verify(meta); source.check(); source.guard.check(p);
                meta=store.append(meta,f.visit.key(),changed); done.add(f.visit.key());
                if(meta.complete()) { deactivate(); note="complete"; }
            }
        } finally { commit.add(System.nanoTime()-t); }
    }
}
