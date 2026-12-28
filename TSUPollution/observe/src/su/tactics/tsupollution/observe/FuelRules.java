package su.tactics.tsupollution.observe;

import com.google.gson.JsonElement;
import com.google.gson.Gson;
import com.mojang.logging.LogUtils;
import java.util.*;
import java.util.function.Predicate;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.util.GsonHelper;
import net.minecraft.util.profiling.ProfilerFiller;
import net.neoforged.neoforge.event.AddReloadListenerEvent;
import su.tactics.tsupollution.api.PollutionAPI.Kind;

/** One server-wide immutable snapshot. Tags are tested at use time, not during reload. */
public final class FuelRules extends SimpleJsonResourceReloadListener {
    record Match(ResourceLocation id,boolean tag) {
        static Match parse(String text) {
            boolean tag=text.startsWith("#");
            return new Match(ResourceLocation.parse(tag?text.substring(1):text),tag);
        }
        boolean matches(ResourceLocation key,Predicate<ResourceLocation> tags) {
            return tag?tags.test(id):id.equals(key);
        }
    }
    record Fuel(Kind kind,Match match,double ticks,double factor) {}
    record Machine(String adapter,Match match,boolean enabled) {}
    record Table(List<Fuel> fuels,List<Machine> machines) {
        boolean enabled(String adapter,ResourceLocation id,Predicate<ResourceLocation> tags,boolean fallback) {
            for(var m:machines)if(m.adapter.equals(adapter)&&m.match.matches(id,tags))return m.enabled;
            return fallback;
        }
        Fuel lookup(Kind kind,ResourceLocation id,Predicate<ResourceLocation> tags) {
            for(var f:fuels)if(f.kind==kind&&f.match.matches(id,tags))return f;
            return null;
        }
    }
    static volatile Table current=new Table(List.of(),List.of());
    private FuelRules(){super(new Gson(),"tsupollution/combustion");}
    public static void register(AddReloadListenerEvent e){e.addListener(new FuelRules());}
    static Table parse(Map<ResourceLocation,JsonElement> data) {
        var fuels=new ArrayList<Fuel>();var machines=new ArrayList<Machine>();
        for(var entry:new TreeMap<>(data).descendingMap().entrySet()) {
            try {
                var obj=entry.getValue().getAsJsonObject();
                if(obj.has("machine")) {
                    var adapter=GsonHelper.getAsString(obj,"adapter");
                    if(!Set.of("furnace","mi_boiler","mek_gas","create_burner","addon").contains(adapter))throw new IllegalArgumentException("adapter");
                    machines.add(new Machine(adapter,Match.parse(GsonHelper.getAsString(obj,"machine")),GsonHelper.getAsBoolean(obj,"enabled")));
                } else {
                    var kind=Kind.valueOf(GsonHelper.getAsString(obj,"kind").toUpperCase(Locale.ROOT));
                    double ticks=GsonHelper.getAsDouble(obj,"ticks",0), factor=GsonHelper.getAsDouble(obj,"factor",1);
                    if(!Double.isFinite(ticks)||ticks<0||!Double.isFinite(factor)||factor<0)throw new IllegalArgumentException("ticks/factor");
                    fuels.add(new Fuel(kind,Match.parse(GsonHelper.getAsString(obj,"fuel")),ticks,factor));
                }
            } catch(RuntimeException ex) {throw new IllegalArgumentException("Invalid combustion rule "+entry.getKey(),ex);}
        }
        fuels.sort(Comparator.comparing(f->f.match.tag));
        machines.sort(Comparator.comparing(m->m.match.tag));
        return new Table(List.copyOf(fuels),List.copyOf(machines));
    }
    @Override protected void apply(Map<ResourceLocation,JsonElement> data,ResourceManager resources,ProfilerFiller profiler) {
        var next=parse(data);
        current=next;
        Combustion.clearWarnings();
        LogUtils.getLogger().info("TSUP combustion: {} fuels, {} machines",next.fuels.size(),next.machines.size());
    }
}
