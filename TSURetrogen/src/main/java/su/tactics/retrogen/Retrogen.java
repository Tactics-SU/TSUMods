package su.tactics.retrogen;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import java.lang.ref.WeakReference;
import java.util.*;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.DimensionArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.rcon.RconConsoleSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

@Mod("tsuretrogen")
public final class Retrogen {
    private final Map<MinecraftServer,Pending> pending=new WeakHashMap<>();
    private record Pending(UUID id,WeakReference<LevelChunk> chunk,Operations.Plan plan,boolean debug) {}
    public Retrogen() {
        var bus=NeoForge.EVENT_BUS;
        bus.addListener(this::commands); bus.addListener(this::loaded); bus.addListener(this::unloaded); bus.addListener(this::tick);
        bus.addListener(this::opening); bus.addListener(this::started); bus.addListener(this::stopping); bus.addListener(this::stopped);
    }
    private void opening(ServerAboutToStartEvent e) { LazyJob.opening(e.getServer()); }
    private void started(ServerStartedEvent e) { LazyJob.started(e.getServer()); }
    private void stopping(ServerStoppingEvent e) { pending.remove(e.getServer()); LazyJob.stopping(e.getServer()); }
    private void stopped(ServerStoppedEvent e) { pending.remove(e.getServer()); LazyJob.stop(e.getServer()); }
    private void loaded(ChunkEvent.Load e) { if(e.getLevel() instanceof ServerLevel l && e.getChunk() instanceof LevelChunk c) LazyJob.loaded(l,c.getPos()); }
    private void unloaded(ChunkEvent.Unload e) { if(e.getLevel() instanceof ServerLevel l && e.getChunk() instanceof LevelChunk c) LazyJob.unloaded(l,c.getPos()); }
    private void tick(LevelTickEvent.Post e) { if(e.getLevel() instanceof ServerLevel l) LazyJob.tick(l); }
    private void commands(RegisterCommandsEvent e) {
        var capabilities=SiteCapabilities.installed();
        var root=Commands.literal("tsuretrogen").requires(Retrogen::operator);
        registerCommands(root,capabilities,false);
        var target=Commands.argument("dimension",DimensionArgument.dimension());
        registerCommands(target,capabilities,true);
        root.then(Commands.literal("in").then(target));
        e.getDispatcher().register(root);
        e.getDispatcher().register(Commands.literal("tsuretrogen-here")
                .requires(s -> operator(s) && s.source instanceof ServerPlayer)
                .executes(c -> {
                    var player=c.getSource().getPlayerOrException();
                    var level=player.serverLevel(); var p=player.blockPosition();
                    String prefix=commandPrefix(c.getSource(),level,!DimensionScope.OVERWORLD.equals(DimensionScope.id(level)));
                    say(c.getSource(),"Preview this chunk: "+prefix+"chunk "+p.getX()+" "+p.getZ()); return 1;
                }));
    }
    private void registerCommands(ArgumentBuilder<CommandSourceStack,?> node,SiteCapabilities capabilities,boolean explicit) {
        register(node,
            c->preview(c,legacyChunk(c),null,explicit),
            c->preview(c,legacyChunk(c),StringArgumentType.getString(c,"selection"),explicit),
            c->apply(c,StringArgumentType.getString(c,"plan"),explicit),capabilities,explicit);
        registerChunk(node,c->preview(c,blockChunk(c),null,explicit),c->preview(c,blockChunk(c),StringArgumentType.getString(c,"selection"),explicit),capabilities);
        node.then(Commands.literal("help").executes(c->help(c.getSource(),level(c,explicit),capabilities,explicit)));
    }
    static ServerLevel level(CommandContext<CommandSourceStack> c,boolean explicit) throws CommandSyntaxException {
        return explicit?DimensionArgument.getDimension(c,"dimension"):c.getSource().getServer().overworld();
    }
    private static ChunkPos legacyChunk(CommandContext<CommandSourceStack> c) {
        return new ChunkPos(IntegerArgumentType.getInteger(c,"cx"),IntegerArgumentType.getInteger(c,"cz"));
    }
    private static boolean operator(CommandSourceStack s) {
        return s.hasPermission(4) && (s.source==s.getServer() || s.source instanceof RconConsoleSource || s.source instanceof ServerPlayer);
    }
    private static int help(CommandSourceStack src,ServerLevel level,SiteCapabilities capabilities,boolean explicit) {
        String prefix=commandPrefix(src,level,explicit);
        var opts=capabilities.flags().stream().map(f->f.token).toList();
        String dim=DimensionScope.id(level);
        say(src,"Dimension: "+dim+"; policy: "+DimensionScope.relative(dim).resolve("policy.json"));
        if(!explicit) say(src,prefix+"in <namespace:id> help — choose another registered dimension. Without 'in', commands target Overworld.");
        helpLines(prefix,opts).forEach(s->say(src,s)); return 1;
    }
    static String commandPrefix(CommandSourceStack src,ServerLevel level,boolean explicit) {
        return (src.source instanceof ServerPlayer?"/tsuretrogen ":"tsuretrogen ")+(explicit?"in "+DimensionScope.id(level)+" ":"");
    }
    static List<String> helpLines(String p,List<String> flags) {
        return List.of(p+"chunk <blockX> <blockZ> [rule] [options] — preview one loaded chunk; confirm with apply <UUID>.",
                p+"area corners <x1> <z1> <x2> <z2> [options] — preview loaded FULL chunks; area <x> <z> <radiusChunks> also works.",
                p+"snapshot [options] (or all preview) — preview coverage from a FULL snapshot, not a count of replacements.",
                "Copy the confirm command: apply <UUID>, area start <UUID>, or all start <UUID>. Preview never writes blocks or ledger.",
                p+"all|area status — progress; statusDetailed — diagnostics; pause / resume — stop or continue the same job.",
                p+"doctor — check config, integrations, index and readiness without changing anything.",
                p+"explain <chunkX> <chunkZ> — inspect one chunk's admission and history (chunk coordinates, no loading).",
                p+"all exclude chunks preview -65 -97, -64 -97 — chunk coordinates, only for a paused all job.",
                p+"all exclude regions preview r.0.-4.mca r.1.-5.mca — separate region list. Copy all exclude apply <token>; job stays paused.",
                "Preview options: "+String.join(", ",flags)+", --debug. --ignore-site-protections bypasses only available site protections.",
                "--force-existing requires one explicit rule on chunk/preview; it does not bypass site guards or completed processing.");
    }
    static void register(LiteralArgumentBuilder<CommandSourceStack> root,Command<CommandSourceStack> plain,Command<CommandSourceStack> selected,Command<CommandSourceStack> apply) {
        register(root,plain,selected,apply,SiteCapabilities.ALL);
    }
    static void register(LiteralArgumentBuilder<CommandSourceStack> root,Command<CommandSourceStack> plain,Command<CommandSourceStack> selected,Command<CommandSourceStack> apply,SiteCapabilities capabilities) {
        register(root,plain,selected,apply,capabilities,false);
    }
    private static void register(ArgumentBuilder<CommandSourceStack,?> root,Command<CommandSourceStack> plain,Command<CommandSourceStack> selected,Command<CommandSourceStack> apply,SiteCapabilities capabilities,boolean explicit) {
        var z=Commands.argument("cz",IntegerArgumentType.integer(-1874999,1874999)).executes(plain);
        z.then(selection(selected,capabilities));
        root.then(Commands.literal("preview").then(Commands.argument("cx",IntegerArgumentType.integer(-1874999,1874999)).then(z)))
            .then(Commands.literal("apply").then(Commands.argument("plan",StringArgumentType.word()).executes(apply)));
        LazyJob.register(root,capabilities,explicit);
        Diagnostics.register(root,explicit);
    }
    static IntegerArgumentType blockCoordinate() {
        return IntegerArgumentType.integer(AreaScope.MIN_BLOCK,AreaScope.MAX_BLOCK);
    }
    private static ChunkPos blockChunk(CommandContext<CommandSourceStack> c) {
        return AreaScope.at(IntegerArgumentType.getInteger(c,"blockX"),IntegerArgumentType.getInteger(c,"blockZ"));
    }
    static void registerChunk(LiteralArgumentBuilder<CommandSourceStack> root,Command<CommandSourceStack> plain,Command<CommandSourceStack> selected) {
        registerChunk(root,plain,selected,SiteCapabilities.ALL);
    }
    static void registerChunk(ArgumentBuilder<CommandSourceStack,?> root,Command<CommandSourceStack> plain,Command<CommandSourceStack> selected,SiteCapabilities capabilities) {
        var z=Commands.argument("blockZ",blockCoordinate()).executes(plain);
        z.then(selection(selected,capabilities));
        root.then(Commands.literal("chunk").then(Commands.argument("blockX",blockCoordinate()).then(z)));
    }
    private static com.mojang.brigadier.builder.RequiredArgumentBuilder<CommandSourceStack,String> selection(Command<CommandSourceStack> cmd,SiteCapabilities capabilities) {
        return Commands.argument("selection",StringArgumentType.greedyString()).executes(cmd).suggests((context,builder)->{
            String input=builder.getRemaining(); int start=input.lastIndexOf(' ')+1;
            var token=builder.createOffset(builder.getStart()+start);
            try {
                var opts=PreviewOptions.parse(input.substring(0,start),capabilities);
                for(var flag:capabilities.flags()) if(flag.token.startsWith(token.getRemaining()) && capabilities.canAdd(opts.sites(),flag)) token.suggest(flag.token);
                if(!opts.debug() && PreviewOptions.DEBUG.startsWith(token.getRemaining())) token.suggest(PreviewOptions.DEBUG);
                if(opts.rule()!=null && !opts.forceExisting() && "--force-existing".startsWith(token.getRemaining())) token.suggest("--force-existing");
            } catch(IllegalArgumentException ignored) { /* malformed prefix */ }
            return token.buildFuture();
        });
    }
    private int preview(CommandContext<CommandSourceStack> ctx,ChunkPos chunk,String selection,boolean explicit) throws CommandSyntaxException {
        var src=ctx.getSource(); var level=level(ctx,explicit);
        var server=src.getServer(); pending.remove(server);
        try {
            var capabilities=SiteCapabilities.installed();
            var opts=PreviewOptions.parse(selection,capabilities);
            boolean verbose=CommandMessages.verbose();
            if(verbose) say(src,"Preview dimension="+DimensionScope.id(level)+" chunk="+chunk+" blockBounds=["+chunk.getMinBlockX()+","+chunk.getMinBlockZ()+".."+chunk.getMaxBlockX()+","+chunk.getMaxBlockZ()+"] "+capabilities.describe(opts.sites(),opts.forceExisting())+" debug="+opts.debug());
            var w=Operations.prepare(level,chunk,opts.rule(),opts.forceExisting(),opts.sites()); var p=w.compute(); var r=p.result();
            if(verbose && w.batch()!=null) w.batch().descriptions().forEach((id,desc)->say(src,"settings "+id+" "+desc));
            w.prior().forEach((id,prior)->{
                var s=r.states().get(id);
                if(!verbose) {
                    if(s!=null && s.startsWith("unsupported:")) say(src,id+": "+s.substring("unsupported:".length()));
                    return;
                }
                String msg=s==null ? "already processed: "+prior : s.equals("ready")||s.equals("empty") ? r.fingerprints().get(id) : s;
                if ("skipped_existing".equals(s)) msg += w.batch().skipReason(id);
                say(src,id+" "+msg+" changes="+r.counts().getOrDefault(id,0));
            });
            var transitions=p.transitions();
            String summary="Preview — "+w.dimension()+" chunk="+chunk+": "+p.blocks().size()+" replacements"+
                    (opts.rule()==null?"":" for "+opts.rule())+(opts.forceExisting()?"; existing ore check bypassed":"")+
                    capabilities.warnings(opts.sites())+(opts.debug()?"; replacement log on":"");
            if(transitions.isEmpty()) {say(src,verbose?"total=0; nothing to apply":summary+"; nothing to apply");return 0;}
            if(verbose) say(src,"On confirmed apply only: "+transitions+" (reserved becomes applied on success; empty is terminal)");
            else if(p.blocks().isEmpty()) summary+="; confirmation records outcomes only";
            var rec=new Pending(UUID.randomUUID(),new WeakReference<>(level.getChunkSource().getChunkNow(chunk.x,chunk.z)),p,opts.debug()); pending.put(server,rec);
            String detail=verbose?"plan="+rec.id+" chunk="+chunk+" total="+p.blocks().size()+" "+capabilities.describe(w.sites(),w.force())+" debug="+rec.debug+" dimension="+w.dimension():summary;
            say(src,detail+"; confirm: "+commandPrefix(src,level,explicit)+"apply "+rec.id); return 1;
        } catch(Exception ex) {return fail(src,ex);}
    }
    private int apply(CommandContext<CommandSourceStack> ctx,String id,boolean explicit) throws CommandSyntaxException {
        var src=ctx.getSource(); var level=level(ctx,explicit);
        var server=src.getServer(); var pendingPlan=pending.get(server);
        try {
            if(pendingPlan!=null && !pendingPlan.plan.work().dimension().equals(DimensionScope.id(level)))
                throw new IllegalArgumentException("Plan is for "+pendingPlan.plan.work().dimension()+"; use its confirm command");
            pending.remove(server);
            if(pendingPlan==null || !pendingPlan.id.toString().equals(id)) throw new IllegalArgumentException("Unknown or expired plan; preview again");
            var p=pendingPlan.plan; var w=p.work(); var c=level.getChunkSource().getChunkNow(w.chunk().x,w.chunk().z);
            if(c==null || c!=pendingPlan.chunk.get()) throw new IllegalStateException("Chunk unloaded; preview again");
            int n=Operations.commit(level,w,p,pendingPlan.debug?new DebugLog.Target(pendingPlan.id,false):null);
            say(src,CommandMessages.verbose()?"applied total="+n+"; chunk="+w.chunk()+" "+SiteCapabilities.installed().describe(w.sites(),w.force())+" debug="+pendingPlan.debug+" dimension="+w.dimension()
                    :"Applied — "+w.dimension()+" chunk="+w.chunk()+": "+n+" replacements"+(n==0?"; outcomes recorded":"")); return 1;
        } catch(Exception ex) {return fail(src,ex);}
    }
    private static void say(CommandSourceStack s,String msg) {s.sendSuccess(()->Component.literal(msg),false);}
    private static int fail(CommandSourceStack s,Exception e) {s.sendFailure(Component.literal("Retrogen refused: "+CommandMessages.reason(e)));return 0;}
}
