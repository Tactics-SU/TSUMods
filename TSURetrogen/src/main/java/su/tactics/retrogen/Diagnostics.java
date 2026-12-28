package su.tactics.retrogen;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.FlatLevelSource;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.neoforged.fml.ModList;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

/** A read-only observation, never a preview or permission to write. */
final class Diagnostics {
    // One bounded metadata audit at a time; don't let repeated commands queue scans
    // or make a tick hash a multi-million-entry index or exclusion file.
    private static final AtomicBoolean AUDITING=new AtomicBoolean();
    private record Settings(Guard.Policy policy,String configuration,Set<ResourceLocation> registered,boolean bulkLimits,boolean generator) {
        boolean usable() { return !registered.isEmpty(); }
        boolean fullyRegistered() { return usable() && registered.size()==policy.allow().size(); }
    }
    private record Integrations(String summary,boolean claimLookupUnavailable) {}
    private record Job(LazyStore.Meta saved,String state,String progress,boolean areaValid) {}
    private record Index(String state,String digest,int size,boolean member,boolean pinReady) {
        Index(String state) { this(state,null,0,false,false); }
        boolean verified() { return digest!=null; }
    }
    private enum Gate { CLEAR, BLOCKED, UNKNOWN }
    private record Check(String text,Gate gate) {
        static Check clear(String text) { return new Check(text,Gate.CLEAR); }
        static Check blocked(String text) { return new Check(text,Gate.BLOCKED); }
        static Check unknown(String text) { return new Check(text,Gate.UNKNOWN); }
    }
    private record ChunkChecks(String residency,boolean full,boolean custom,Check scope,Check structures,Check waystones,Check claims,Check ledger) {}

    static void register(ArgumentBuilder<CommandSourceStack,?> root,boolean explicit) {
        root.then(Commands.literal("doctor").executes(c->run(c,explicit,null)));
        root.then(Commands.literal("explain").then(Commands.argument("chunkX",coordinate())
                .then(Commands.argument("chunkZ",coordinate()).executes(c->run(c,explicit,new ChunkPos(
                        IntegerArgumentType.getInteger(c,"chunkX"),IntegerArgumentType.getInteger(c,"chunkZ")))))));
    }
    private static IntegerArgumentType coordinate() { return IntegerArgumentType.integer(-Guard.COORD_LIMIT,Guard.COORD_LIMIT); }

    private static int run(CommandContext<CommandSourceStack> context,boolean explicit,ChunkPos chunk) throws CommandSyntaxException {
        var level=Retrogen.level(context,explicit);
        var source=context.getSource(); var server=level.getServer();
        if(!server.isSameThread()) return fail(source,"requires the server thread");
        if(!AUDITING.compareAndSet(false,true)) return fail(source,"another metadata check is running; retry shortly");
        boolean started=false;
        try {
            String dimension=DimensionScope.id(level);
            Path root=DimensionScope.root(server), dir;
            try { dir=DimensionScope.checkedDir(root,dimension); }
            catch(IOException | RuntimeException ex) { return fail(source,dimension+": data directory invalid or unreadable; readiness unknown"); }
            long seed=level.getSeed();
            var settings=settings(level,dir,dimension);
            var store=new LazyStore(dir,dimension);
            var job=job(level,store,seed,dimension);
            var capabilities=SiteCapabilities.installed();
            GuardClaims claims=null;
            if(capabilities.claims()) {
                try { claims=GuardClaims.load(); }
                catch(IOException ex) { /* represented as unavailable */ }
            }
            var integrations=integrations(capabilities,claims,settings.policy());
            var checks=chunk==null?null:chunkChecks(level,dir,chunk,settings,capabilities,claims);
            var worker=new Thread(() -> {
                String result;
                try {
                    Path checked=DimensionScope.checkedDir(root,dimension);
                    var index=index(checked,seed,dimension,settings.policy(),chunk);
                    String exclusion=exclusions(checked,dimension,job,chunk);
                    result=chunk==null?doctor(dimension,settings,job,integrations,index,exclusion)
                            :explain(dimension,chunk,settings,job,checks,index,exclusion);
                } catch(IOException | RuntimeException ex) { result=null; }
                finally { AUDITING.set(false); }
                String line=result;
                if(server.isRunning()) server.execute(()->{
                    if(line==null) fail(source,dimension+": metadata check unavailable; readiness unknown");
                    else source.sendSuccess(()->Component.literal(line),false);
                });
            },"tsuretrogen-diagnostics");
            worker.setDaemon(true);
            worker.setPriority(Thread.NORM_PRIORITY-1);
            worker.start(); started=true;
            return 1;
        } catch(RuntimeException ex) { return fail(source,"check unavailable; readiness unknown"); }
        finally { if(!started) AUDITING.set(false); }
    }

    private static Settings settings(ServerLevel level,Path dir,String dimension) {
        Guard.Policy policy=null;
        String configuration="policy=unreadable";
        Set<ResourceLocation> registered=Set.of();
        try {
            policy=Guard.readPolicy(dir,dimension);
            int allowed=policy.allow().size();
            try {
                int hosts=HostPalette.resolve(policy.hosts(),dimension).size();
                var placed=level.registryAccess().registryOrThrow(Registries.PLACED_FEATURE);
                registered=policy.allow().stream().filter(id->placed.getOptional(id).isPresent()).collect(Collectors.toUnmodifiableSet());
                configuration="policy=valid rulesRegistered="+registered.size()+"/"+allowed+" hosts="+hosts+
                        (policy.reviewed().isEmpty() && policy.reviewedAreas().isEmpty()?" review=empty":" review=configured");
            } catch(IOException | RuntimeException ex) { configuration="policy=parsed; hosts or placed-feature registry invalid or unreadable"; }
        } catch(NoSuchFileException ex) { configuration="policy=missing"; }
        catch(IOException | RuntimeException ex) { configuration="policy=invalid-or-unreadable"; }
        boolean limits=true;
        try { LazyLimits.read(); }
        catch(RuntimeException ex) { limits=false; }
        var generator=level.getChunkSource().getGenerator().getClass();
        return new Settings(policy,configuration,registered,limits,!level.isDebug() &&
                (generator==NoiseBasedChunkGenerator.class || generator==FlatLevelSource.class));
    }

    private static Integrations integrations(SiteCapabilities capabilities,GuardClaims claims,Guard.Policy policy) {
        String ftb="not-installed";
        if(capabilities.claims()) {
            ftb="unavailable";
            if(claims!=null) try { claims.currentManager(); ftb="manager-ready"; }
            catch(IOException ex) { /* presence is not readiness */ }
        }
        String binding=policy==null?"unknown":policy.claimExceptions().isEmpty()?"none":
                ftb.equals("manager-ready")?"verify-per-chunk":"unverifiable";
        String nc=ModList.get().getModContainerById("nuclearcraft").map(m->
                m.getModInfo().getVersion().toString().equals("1.3.6")?"1.3.6-detected":"unsupported-version").orElse("not-installed");
        return new Integrations("FTB="+ftb+" claimBindings="+binding+" Waystones="+(capabilities.waystones()?"guard-enabled":"not-installed")+
                " structures=guard-enabled NuclearCraft="+nc+" RESTORE-config="+
                (RetrogenApi.restoreEnabled(System.getProperty("tsuretrogen.api.restoreEnabled"))?"enabled":"disabled"),ftb.equals("unavailable"));
    }

    private static Job job(ServerLevel level,LazyStore store,long seed,String dimension) {
        try {
            var saved=store.read();
            boolean active=LazyJob.diagnosticActive(level);
            if(saved==null) return new Job(null,active?"unknown":"none","n/a",false);
            String progress;
            try { progress=store.diagnosticProgressLength(saved)?"length-ok (not audited)":"invalid-length-or-type"; }
            catch(IOException | RuntimeException ex) { progress="unavailable"; }
            boolean areaValid=saved.area()!=null && saved.index().equals(saved.area().digest(seed,dimension));
            String state=active?"active":saved.complete()?"complete":saved.active()?"paused-recorded-active (not durably paused)":"paused";
            return new Job(saved,state,progress,areaValid);
        } catch(IOException | RuntimeException ex) { return new Job(null,"unknown","unavailable",false); }
    }

    private static Index index(Path dir,long seed,String dimension,Guard.Policy policy,ChunkPos chunk) {
        var file=dir.resolve("old-index.bin");
        try { Files.readAttributes(file,BasicFileAttributes.class,NOFOLLOW_LINKS); }
        catch(NoSuchFileException ex) { return new Index("missing"); }
        catch(IOException | RuntimeException ex) { return new Index("unreadable"); }
        LazyPin pin=null;
        try { if(policy!=null) pin=LazyPin.read(dir); }
        catch(IOException | RuntimeException ex) { /* validated membership and pin support are separate */ }
        OldIndex old;
        try { old=OldIndex.load(file,seed,dimension); }
        catch(IOException | RuntimeException ex) { return new Index("invalid-or-unreadable"); }
        boolean pinnable=false;
        if(pin!=null && old.fingerprint().equals(pin.digest())) try {
            policy.verifyCurrent(dir); pin.check(); pinnable=true;
        } catch(IOException | RuntimeException ex) { /* changed or cannot verify */ }
        return new Index("verified",old.fingerprint(),old.size(),chunk!=null && old.contains(chunk),pinnable);
    }

    private static String exclusions(Path dir,String dimension,Job job,ChunkPos chunk) {
        var saved=job.saved();
        if(saved==null) return job.state().equals("none")?"none":"unknown";
        if(saved.exclusions()==null) return "none";
        try {
            var entries=new LazyExclusionFile(dir,dimension).read(saved.id(),saved.exclusions());
            return chunk==null?"verified":entries.contains(chunk.toLong())?"excluded":"not-excluded";
        } catch(IOException | RuntimeException ex) { return "unknown"; }
    }

    private static String doctor(String dimension,Settings c,Job j,Integrations integrations,Index index,String exclusion) {
        boolean reviewed=c.policy()!=null && !(c.policy().reviewed().isEmpty() && c.policy().reviewedAreas().isEmpty());
        String chunk= !c.usable() || !reviewed?"blocked (policy/hosts/rules/review)":
                !c.generator()?"blocked (unsupported generator)":integrations.claimLookupUnavailable()?"unverified (FTB)":"preview-required";
        String bulk= !chunk.equals("preview-required")?chunk:
                !c.bulkLimits()?"blocked (lazy limits)":!c.fullyRegistered()?"blocked (unregistered rules)":
                j.state().equals("unknown") || exclusion.equals("unknown")?"unverified (saved job)":"preview-required";
        String all=index.state().equals("missing")?"blocked (no historical index)":!index.pinReady()?"unverified (index/pin)":
                index.size()==0?"blocked (empty index)":bulk;
        return "Doctor — "+dimension+": "+c.configuration()+" generator="+(c.generator()?"supported":"unsupported")+
                " lazyLimits="+(c.bulkLimits()?"valid":"invalid (check tsuretrogen.lazy JVM properties)")+"; "+integrations.summary()+
                "; index="+index.state()+" pin="+(!index.verified()?"n/a":index.pinReady()?"verified":"unverified")+
                "; job="+j.state()+(j.saved()==null?"":"/"+(j.saved().area()==null?"all":j.areaValid()?"area":"area-digest-invalid"))+
                " progress="+j.progress()+" jobExclusions="+exclusion+
                "; chunk="+chunk+" area="+bulk+" all="+all+" (no scope scan, placement test or write check)";
    }

    private static ChunkChecks chunkChecks(ServerLevel level,Path dir,ChunkPos pos,Settings settings,SiteCapabilities caps,GuardClaims lookup) {
        var policy=settings.policy();
        Check scope;
        if(policy==null) scope=Check.unknown("policy-unknown");
        else {
            var match=new ArrayList<String>(4);
            boolean point=policy.reviewed().contains(pos), rect=policy.reviewedAreas().stream().anyMatch(a->a.contains(pos));
            boolean excluded=policy.excluded().contains(pos), excludedRect=policy.excludedAreas().stream().anyMatch(a->a.contains(pos));
            if(point) match.add("reviewed"); if(rect) match.add("reviewed-area");
            if(excluded) match.add("excluded"); if(excludedRect) match.add("excluded-area");
            scope=excluded || excludedRect?Check.blocked(String.join("+",match)):
                    point || rect?Check.clear(String.join("+",match)):Check.blocked("not-reviewed");
        }
        var live=level.getChunkSource().getChunkNow(pos.x,pos.z);
        boolean full=live!=null && live.getPos().equals(pos) && live.getFullStatus().isOrAfter(FullChunkStatus.FULL);
        boolean custom=full && live.getClass()!=LevelChunk.class;
        String residency=!full?"not loaded FULL":custom?"loaded FULL (custom chunk)":"loaded FULL";
        Check structures=liveProtection(full && !custom,()->Guard.hasStructures(live));
        Check waystones=!caps.waystones()?Check.clear("not-installed"):liveProtection(full && !custom,()->Guard.hasWaystones(live));
        return new ChunkChecks(residency,full,custom,scope,structures,waystones,claims(level,pos,policy,caps,lookup),ledger(dir,pos,settings));
    }

    private static Check liveProtection(boolean full,BooleanSupplier hazard) {
        if(!full) return Check.unknown("unknown");
        try { return hazard.getAsBoolean()?Check.blocked("present"):Check.clear("clear"); }
        catch(RuntimeException | LinkageError ex) { return Check.unknown("check-unavailable"); }
    }

    private static Check claims(ServerLevel level,ChunkPos pos,Guard.Policy policy,SiteCapabilities caps,GuardClaims lookup) {
        if(policy==null) return Check.unknown("policy-unknown");
        var expected=policy.claimExceptions().get(pos);
        if(!caps.claims()) return expected==null?Check.clear("not-installed"):Check.blocked("binding-needs-FTB");
        if(lookup==null) return Check.unknown("lookup-unavailable");
        try {
            return switch(lookup.inspect(level,pos,expected)) {
                case UNCLAIMED -> Check.clear("unclaimed");
                case BOUND -> Check.clear("binding-matched");
                case CLAIMED -> Check.blocked("claimed");
                case BINDING_MISSING -> Check.blocked("required-claim-missing");
                case BINDING_MISMATCH -> Check.blocked("binding-mismatch");
            };
        } catch(IOException ex) { return Check.unknown("lookup-unavailable"); }
    }

    private static Check ledger(Path dir,ChunkPos pos,Settings settings) {
        Map<ResourceLocation,String> states;
        try { states=GuardLedger.states(dir,pos); }
        catch(IOException | RuntimeException ex) { return Check.unknown("unreadable-or-invalid"); }
        long applied=states.values().stream().filter("applied"::equals).count();
        long reserved=states.values().stream().filter("reserved"::equals).count();
        long empty=states.values().stream().filter("empty"::equals).count();
        long skipped=states.values().stream().filter("skipped_existing"::equals).count();
        String history="applied="+applied+" reserved="+reserved+" empty="+empty+" skipped_existing="+skipped;
        if(settings.policy()==null) return Check.unknown(history+" allowedPending=unknown");
        long pending=settings.policy().allow().stream().filter(id->!states.containsKey(id)).count();
        long registeredPending=settings.registered().stream().filter(id->!states.containsKey(id)).count();
        return new Check(history+" allowedPending="+pending+" registeredPending="+registeredPending,
                pending==0?Gate.BLOCKED:registeredPending==0?Gate.UNKNOWN:Gate.CLEAR);
    }

    private static String explain(String dimension,ChunkPos chunk,Settings c,Job j,ChunkChecks k,Index index,String excluded) {
        boolean outside=k.scope().gate()==Gate.BLOCKED;
        boolean historical=index.member();
        String membership=!index.verified()?"unknown (index "+index.state()+")":historical?"member":"not-member";
        String current=ordinary(c,k);
        // Snapshot membership is geometry, not current residency, ledger completion or a live protection decision.
        String all=outside?"outside (policy scope)":!historical && index.verified()?"outside (not in snapshot)":
                !index.pinReady() || k.scope().gate()==Gate.UNKNOWN?"unknown (index/policy pin)":"member (live checks still apply)";
        var m=j.saved();
        String jobScope=m==null?j.state():m.area()!=null?"area/"+(!j.areaValid()?"unknown":m.area().contains(chunk)?"frozen-member":"not-frozen"):
                "all/"+(!index.pinReady() || c.policy()==null || !m.index().equals(index.digest()) || !m.policy().equals(c.policy().hash())?
                        "unknown (approval inputs not verified)":historical && !outside?"approved-scope":"outside-approved-scope");
        String jobGate=m==null?j.state():excluded.equals("excluded")?"blocked (saved all exclusion)":
                excluded.equals("unknown") || jobScope.contains("unknown")?"unverified":
                jobScope.endsWith("not-frozen") || jobScope.endsWith("outside-approved-scope")?"blocked (outside saved scope)":
                m.complete()?"complete":c.policy()==null || !m.policy().equals(c.policy().hash())?"unverified (saved policy differs)":
                "progress not checked per chunk";
        return "Explain — "+dimension+" chunk="+chunk.x+","+chunk.z+" (chunk coordinates): "+k.residency()+
                "; scope="+k.scope().text()+"; historical="+membership+" newAllScope="+all+
                "; jobScope="+jobScope+" jobExclusion="+excluded+" savedJob="+jobGate+
                "; ledger: "+k.ledger().text()+"; default protections: structures="+k.structures().text()+
                " Waystones="+k.waystones().text()+" FTB="+k.claims().text()+
                "; chunk="+current+" (observation only; not an approval)";
    }

    private static String ordinary(Settings c,ChunkChecks k) {
        var checks=Map.of("policy scope",k.scope(),"structures",k.structures(),"Waystones",k.waystones(),"FTB",k.claims(),"ledger",k.ledger());
        var deny=new ArrayList<String>(); var unknown=new ArrayList<String>();
        if(!c.usable()) deny.add("configuration");
        if(!c.generator() || k.custom()) deny.add("unsupported terrain");
        if(!k.full()) deny.add("not loaded FULL");
        checks.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(e->{
            if(e.getValue().gate()==Gate.BLOCKED) deny.add(e.getKey());
            if(e.getValue().gate()==Gate.UNKNOWN) unknown.add(e.getKey());
        });
        if(!deny.isEmpty()) return "blocked ("+String.join(", ",deny)+")";
        if(!unknown.isEmpty()) return "unverified ("+String.join(", ",unknown)+")";
        return "preview-required (placement and existing ore not tested)";
    }

    private static int fail(CommandSourceStack source,String message) {
        source.sendFailure(Component.literal("Retrogen diagnostics: "+message));
        return 0;
    }

    private Diagnostics() {}
}
