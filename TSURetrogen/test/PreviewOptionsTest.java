package su.tactics.retrogen;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.DimensionArgument;
import net.minecraft.world.level.ChunkPos;

/** No game or service. Exercise command grammar and the same live guard dispatch used by capture and commit. */
public final class PreviewOptionsTest {
    static final String ID="test:ore", FORCE="--force-existing";
    static final String[] FLAGS={"--ignore-claims","--ignore-structures","--ignore-waystones","--ignore-site-protections","--debug"};
    static final int[] ADDS={1,2,4,7,8};
    static SiteMode mode(int n) { return new SiteMode((n&1)!=0,(n&2)!=0,(n&4)!=0); }
    static void check(boolean ok) { if (!ok) throw new AssertionError(); }
    static void valid(String args,String rule,boolean force,int mask) {
        if (!PreviewOptions.parse(args).equals(new PreviewOptions(rule,force,mode(mask),(mask&8)!=0))) throw new AssertionError(args);
    }
    static void invalid(String args) {
        try { PreviewOptions.parse(args); throw new AssertionError(args); } catch (IllegalArgumentException expected) {}
    }
    static boolean terminal(CommandDispatcher<CommandSourceStack> d,String cmd) {
        return terminalRoot(d,"all "+cmd);
    }
    static boolean terminalRoot(CommandDispatcher<CommandSourceStack> d,String cmd) {
        ParseResults<CommandSourceStack> p=d.parse("tsuretrogen "+cmd, (CommandSourceStack)null);
        return !p.getReader().canRead() && p.getContext().getCommand()!=null;
    }
    // Exhaust the flag sequences to length four, including both shorthand overlap orders.
    static void sequences(CommandDispatcher<CommandSourceStack> d,String tail,int depth,int mask,boolean ok) {
        check(terminal(d,"preview"+tail)==ok);
        check(terminalRoot(d,"snapshot"+tail)==ok && terminalRoot(d,"area -17 0 3"+tail)==ok && terminalRoot(d,"area corners 3 -17 -2 15"+tail)==ok);
        if (ok) {
            valid(tail,null,false,mask); valid(ID+tail,ID,false,mask);
            valid(ID+" "+FORCE+tail,ID,true,mask); valid(ID+tail+" "+FORCE,ID,true,mask);
        } else {
            invalid(tail); invalid(ID+tail); invalid(ID+" "+FORCE+tail);
        }
        if(depth<4) for(int i=0;i<FLAGS.length;i++) sequences(d,tail+" "+FLAGS[i],depth+1,mask|ADDS[i],ok&&(mask&ADDS[i])==0);
    }
    static void parser() {
        var root=LiteralArgumentBuilder.<CommandSourceStack>literal("tsuretrogen"); Retrogen.register(root,c->1,c->1,c->1);
        Retrogen.registerChunk(root,c->1,c->1);
        var target=Commands.argument("dimension",DimensionArgument.dimension());
        Diagnostics.register(target,true);
        root.then(Commands.literal("in").then(target));
        var d=new CommandDispatcher<CommandSourceStack>(); d.register(root);
        for(String good:List.of("chunk -17 32","chunk -17 32 "+ID+" "+FORCE,"area -1 -1 0","area 32 0 8 --debug","area start abc","area status","area pause","area resume")) check(terminalRoot(d,good));
        for(String bad:List.of("chunk","chunk ~ ~","area","area 0 0 -1","area 0 0 9","area 30000000 0 0","area 0 0 1 "+FORCE,"area corners 0 1 2","area corners 0 ~ 0 0","area corners 0 0 0 30000000","area corners 0 0 0 0 "+FORCE,"area resume --ignore-claims","area start abc --debug","snapshot start abc")) check(!terminalRoot(d,bad));
        check(terminalRoot(d,"preview -42 100 --debug") && terminalRoot(d,"preview 1 2 "+ID+" "+FORCE+" --debug"));
        check(terminalRoot(d,"apply abc") && !terminalRoot(d,"apply abc --debug") && !terminalRoot(d,"apply --debug abc"));
        valid(ID+" --debug "+FORCE+" --ignore-site-protections",ID,true,15);
        for(String bad:List.of("--debug "+ID,"--debug --force-existing","--Debug","--debug=true","--debug --debug")) invalid(bad);
        sequences(d,"",0,0,true); valid(null,null,false,0); valid(ID+" "+FLAGS[0]+" "+FORCE+" "+FLAGS[2],ID,true,5);
        for(String bad:List.of(FORCE,FORCE+" "+FLAGS[3],FLAGS[0]+" "+FORCE,FLAGS[1]+" "+ID,ID+" test:other",ID+" "+FORCE+" "+FORCE,
                ID+" --unknown","ore","--unknown","--ignore-structures=true","--ignore-structure","--IGNORE-WAYSTONES","--ignore-site-protections,","test:")) invalid(bad);
        for(String good:List.of("pause","status","statusDetailed","resume","start abc")) check(terminal(d,good));
        for(String good:List.of("doctor","explain -1874999 1874999","explain -1 -17","in minecraft:the_nether doctor","in pack:mine/world explain -2 0"))
            check(terminalRoot(d,good));
        var restricted=new CommandDispatcher<CommandSourceStack>();
        var restrictedRoot=Commands.literal("tsuretrogen").requires(s->false);
        Diagnostics.register(restrictedRoot,false); restricted.register(restrictedRoot);
        check(!terminalRoot(restricted,"doctor") && !terminalRoot(restricted,"explain 0 0"));
        for(String bad:List.of("doctor --debug","explain","explain 0","explain ~ 0","explain 0 1875000","explain -1875000 0","explain 0 0 --ignore-claims"))
            check(!terminalRoot(d,bad));
        for(String flag:FLAGS) for(String op:List.of("start abc ","resume ","pause ","status ","statusDetailed ")) check(!terminal(d,op+flag));
        for(String bad:List.of("preview "+FORCE,"preview --unknown","preview "+ID,"preview --ignore-structures=true")) check(!terminal(d,bad));
        check(PreviewOptions.mode(true).contains("WARNING: FTB claims ignored"));
        check(!PreviewOptions.mode(false).contains("ignored"));
    }
    static int apiCalls;
    public static Object api() { apiCalls++; return new Object(); }
    public static boolean unavailable() { return false; }
    static void protections() throws Exception {
        var bound=new ChunkPos(1,2); var free=new ChunkPos(3,4); var excluded=new ChunkPos(5,6);
        String text="""
            {"allow":["test:ore"],"reviewedAreas":[[1,2,5,6]],"reviewed":[],"excluded":["5,6"],
            "claimExceptions":{"1,2":"12345678-1234-1234-1234-123456789abc"}}
            """;
        var policy=Guard.parse(text.getBytes(StandardCharsets.UTF_8));
        var unavailable=new GuardClaims(PreviewOptionsTest.class.getMethod("api"),PreviewOptionsTest.class.getMethod("unavailable"),null,null,null);
        for(int mask=0;mask<8;mask++) {
            var sites=mode(mask); var ignore=sites.ignoreClaims();
            String label=sites.describe(false);
            check(label.contains("forceExisting=false") && label.contains("ignoreClaims="+ignore)
                    && label.contains("ignoreStructures="+sites.ignoreStructures()) && label.contains("ignoreWaystones="+sites.ignoreWaystones()));
            check(label.contains("WARNING")== (mask!=0));
            var g=new Guard(null,null,policy,unavailable,sites);
            check(g.inScope(bound) && g.inScope(free) && !g.inScope(excluded) && !g.inScope(new ChunkPos(0,0)));
            try { g.select("test:other"); throw new AssertionError(); } catch(IllegalArgumentException expected) {}
            for(var pos:List.of(bound,free)) {
                int calls=apiCalls;
                try { g.checkClaim(pos); check(ignore); }
                catch(IOException ex) { check(!ignore && ex.getMessage().contains("manager not loaded")); }
                check(apiCalls==calls+(ignore?0:1));
            }
            var absent=new Guard(null,null,policy,null,sites);
            // Every possible site hazard against every possible mode, including masked lookups never invoked.
            for(int hazards=0;hazards<8;hazards++) {
                int h=hazards; String reason=(h & ~mask & 2)!=0?"Structure":(h & ~mask & 4)!=0?"Waystones":(h & ~mask & 1)!=0?"required to verify team":null;
                try {
                    absent.checkSites((h&1)!=0?bound:free,()->{ check(!sites.ignoreStructures()); return (h&2)!=0; },
                        ()->{ check(!sites.ignoreWaystones()); return (h&4)!=0; });
                    check(reason==null);
                } catch(IOException e) { check(reason!=null && e.getMessage().contains(reason)); }
            }
            for(boolean force:List.of(false,true)) {
                var work=new Operations.Work(bound,force?ID:null,force,sites,g.fingerprint(),Map.of(),null);
                var plan=work.compute(); check(plan.work()==work && plan.work().sites().equals(sites) && plan.work().force()==force);
                check(sites.describe(force).contains("forceExisting="+force));
            }
        }
        check(new Operations.Work(bound,null,false,policy.hash(),Map.of(),null).sites().equals(mode(0)));
        check(new Operations.Work(bound,null,false,true,policy.hash(),Map.of(),null).sites().equals(mode(1)));
    }
    static void capabilities() throws Exception {
        var p=new ChunkPos(1,2); var unbound=new ChunkPos(3,4);
        var policy=Guard.parse("""
            {"allow":["test:ore"],"reviewed":["1,2","3,4"],"excluded":[],
            "claimExceptions":{"1,2":"12345678-1234-1234-1234-123456789abc"}}
            """.getBytes(StandardCharsets.UTF_8));
        for (int mask=0; mask<4; mask++) {
            var caps=new SiteCapabilities((mask&1)!=0,(mask&2)!=0);
            var root=LiteralArgumentBuilder.<CommandSourceStack>literal("tsuretrogen");
            Retrogen.register(root,c->1,c->1,c->1,caps); Retrogen.registerChunk(root,c->1,c->1,caps);
            var d=new CommandDispatcher<CommandSourceStack>(); d.register(root);
            var real=PreviewOptions.parse("--ignore-site-protections",caps).sites();
            check(real.ignoreClaims()==caps.claims() && real.ignoreStructures() && real.ignoreWaystones()==caps.waystones());
            String output=caps.describe(real,false);
            String help=String.join("\n",Retrogen.helpLines("/tsuretrogen ",caps.flags().stream().map(f->f.token).toList()));
            check(output.contains("ignoreClaims")==caps.claims() && output.contains("ignoreWaystones")==caps.waystones());
            for (var flag:List.of(SiteMode.Flag.CLAIMS,SiteMode.Flag.WAYSTONES)) {
                boolean installed=caps.supports(flag);
                check(help.contains(flag.token)==installed);
                for (String cmd:List.of("snapshot ","all preview ","area 0 0 0 ","chunk 0 0 ","preview 0 0 ")) {
                    var parsed=d.parse("tsuretrogen "+cmd+"--ignore-",(CommandSourceStack)null);
                    check(d.getCompletionSuggestions(parsed).join().getList().stream().anyMatch(s->s.getText().equals(flag.token))==installed);
                }
                if (!installed) {
                    try { PreviewOptions.parse(flag.token,caps); throw new AssertionError(); }
                    catch(IllegalArgumentException expected) { check(expected.getMessage().contains("requires")); }
                }
            }
            if (!caps.claims()) {
                var g=new Guard(null,null,policy,null,mode(1),caps); // stored legacy bypass must not waive a required missing API
                try { g.checkClaim(p); throw new AssertionError(); }
                catch(IOException expected) { check(expected.getMessage().contains("required to verify team")); }
                g.checkClaim(unbound);
            }
            if (!caps.waystones()) {
                var g=new Guard(null,null,policy,null,SiteMode.NONE,caps);
                g.checkSites(unbound,()->false,()->{throw new AssertionError("scanned for absent mod");});
            }
        }
    }
    public static void main(String[] args) throws Exception {
        parser(); protections(); capabilities();
        check(CommandMessages.progress("idle","qa:empty",0,0,0).equals("No job — qa:empty"));
        check(CommandMessages.progress("paused","minecraft:overworld",543,66461,0).endsWith("(0.82%)"));
        check(CommandMessages.progress("active","qa:large",3999999,4000000,0).endsWith("(99.99%)"));
        check(CommandMessages.progress("complete","qa:large",4000000,4000000,0).endsWith("(100.00%)"));
        check(CommandMessages.progress("complete","qa:large",0,10,10).endsWith("0 / 10 chunks processed; excluded=10; remaining=0"));
        String unsaved=CommandMessages.compactStatus("paused","qa:large",2,10,3,true);
        check(unsaved.contains("done=2") && unsaved.contains("excluded=3") && unsaved.contains("remaining=5") && unsaved.contains("not durably paused"));
        String saved=CommandMessages.compactStatus("paused","qa:large",2,10,0,false);
        check(saved.contains("done=2") && saved.contains("excluded=0") && saved.contains("remaining=8") && !saved.contains("not durably paused"));
        System.out.println("OK: 781 flag sequences, command confirmations, guard dispatch, immutable work and four optional integration combinations");
    }
}
