package tsu.geology.mod;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import snownee.jade.api.*;
import snownee.jade.api.config.IPluginConfig;

@WailaPlugin
public final class StationJade implements IWailaPlugin {
    public void register(IWailaCommonRegistration r){r.registerBlockDataProvider(new Data(),GS.class);r.registerBlockDataProvider(new Data(),Rig.class);}
    public void registerClient(IWailaClientRegistration r){r.registerBlockComponent(new Tip(),GS.Console.class);r.registerBlockComponent(new Tip(),Rig.Well.class);}
    static final ResourceLocation ID=ResourceLocation.fromNamespaceAndPath("tsugeology","station");
    static final class Data implements IServerDataProvider<BlockAccessor> {
        public ResourceLocation getUid(){return ID;}
        public void appendServerData(CompoundTag t,BlockAccessor a){
            if(a.getBlockEntity() instanceof Rig rig){
                var h=rig.hole;t.putIntArray("rb1",new int[]{rig.status(),h.energy,h.size(),rig.collar(),rig.rods()});
            }
            if(a.getBlockEntity() instanceof GS gs){
                var s=gs.scan;var run=gs.survey;
                if(run!=null)t.putIntArray("gs1",new int[]{gs.fault,s.energy,run.method,run.ticks(),run.run?1:0,run.order.length-run.cursor,run.order.length,run.cost(GS.tuning)});
                else t.putIntArray("gs1",new int[]{gs.fault,s.energy,s.method,s.ticks(),s.run?1:0,s.remaining,s.order.length,s.demand()});
            }
        }
    }
    static final class Tip implements IBlockComponentProvider {
        public ResourceLocation getUid(){return ID;}
        public void appendTooltip(ITooltip tip,BlockAccessor a,IPluginConfig cfg){
            int[] rb=a.getServerData().getIntArray("rb1");
            if(rb.length==5){
                tip.add(Component.translatable("geo.rb.state."+rb[0]));tip.add(Component.literal(rb[1]+" FE · Y "+(rb[3]-Math.max(0,rb[2]-1))));
                tip.add(Component.translatable("geo.rb.count",rb[2],rb[4]));return;
            }
            int[] d=a.getServerData().getIntArray("gs1");if(d.length!=8)return;
            int rate=d[7];if(d[2]>=0&&d[2]<4)tip.add(Component.literal(Response.Method.values()[d[2]].name()));
            tip.add(Component.translatable("geo.state."+(d[0]!=0?d[0]:d[5]==0?7:d[4]==0?0:d[1]<rate?8:9)));
            tip.add(Component.literal(d[1]+" / "+Scan.CAP+" FE · "+d[7]+" FE/t"));
            tip.add(Component.literal((d[6]-d[5])+" / "+d[6]+" · "+((d[3]+19)/20)+" s"));
        }
    }
}
