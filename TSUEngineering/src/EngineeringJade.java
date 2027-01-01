package su.tactics.engineering;

import java.util.Locale;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import snownee.jade.api.*;
import snownee.jade.api.config.IPluginConfig;
import su.tactics.engineering.api.MachineController;
import su.tactics.engineering.api.ModuleSnapshot;
import su.tactics.engineering.api.WorkResult.State;

/** Optional integration. Jade discovers this class on both sides. */
@WailaPlugin
public final class EngineeringJade implements IWailaPlugin {
    private static final ResourceLocation ID=ResourceLocation.fromNamespaceAndPath("tsuengineering","machine");
    private static final String KEY="tsuengineering:machine";

    @Override public void register(IWailaCommonRegistration registration) {
        // Jade indexes concrete class hierarchies, not the MachineController interface.
        registration.registerBlockDataProvider(new Data(),BlockEntity.class);
    }
    @Override public void registerClient(IWailaClientRegistration registration) {
        registration.registerBlockComponent(new Tip(),Block.class);
    }

    static final class Data implements IServerDataProvider<BlockAccessor> {
        public ResourceLocation getUid(){return ID;}
        public boolean shouldRequestData(BlockAccessor a){return a.getBlockEntity() instanceof MachineController;}
        public void appendServerData(CompoundTag root,BlockAccessor a){
            var be=a.getBlockEntity();
            if(!(be instanceof MachineController))return;
            var tag=new CompoundTag();
            var assembly=Machines.inspect(be);
            var modules=assembly.modules();
            if(modules.state()==ModuleSnapshot.State.READY){
                tag.putString("module",modules.type().getDescriptionId());
                tag.putInt("count",modules.count());
            }
            var state=assembly.fault();
            var problem=assembly.problem();
            String electric=null;
            if(assembly.drive() instanceof ElectricDrive motor){
                electric=motor.describe(tag,be.getBlockPos(),modules);
            }else if(assembly.drive() instanceof Drive shaft){
                var drive=shaft.snapshot(assembly.layout().minRpm());
                state=drive.state();
                if(state!=State.UNLOADED){
                    tag.putFloat("rpm",drive.rpm());
                    tag.putFloat("requested",drive.requested());
                    tag.putFloat("actual",drive.actual());
                    tag.putFloat("available",drive.available());
                }
            }
            if(assembly.fault()==null){
                for(var port:assembly.ports())if(port.busyFor(be)){
                    electric=null;
                    state=State.BUSY;
                    problem=port.getBlockPos();
                    break;
                }
            }
            tag.putString("state",electric!=null ? electric : modules.state()==ModuleSnapshot.State.MIXED ? "mixed" : state.name().toLowerCase(Locale.ROOT));
            if(problem!=null)tag.putString("at",problem.toShortString());
            root.put(KEY,tag);
        }
    }

    static final class Tip implements IBlockComponentProvider {
        public ResourceLocation getUid(){return ID;}
        private static String value(CompoundTag tag,String key){
            float v=tag.getFloat(key);
            return v==(int)v ? Integer.toString((int)v) : String.format(Locale.ROOT,"%.1f",v);
        }
        public void appendTooltip(ITooltip tip,BlockAccessor a,IPluginConfig cfg){
            if(!(a.getBlockEntity() instanceof MachineController) || !a.getServerData().contains(KEY))return;
            var tag=a.getServerData().getCompound(KEY);
            if(tag.contains("module"))tip.add(Component.translatable(tag.getString("module")).append(" × "+tag.getInt("count")));
            var status=Component.translatable("machine.tsuengineering."+tag.getString("state"));
            if(tag.contains("at"))status.append(" · "+tag.getString("at"));
            tip.add(status);
            if(tag.contains("fe")){
                tip.add(Component.translatable("machine.tsuengineering.charge",tag.getInt("fe"),tag.getInt("capacity")));
                tip.add(Component.translatable("machine.tsuengineering.draw",tag.getInt("requested"),tag.getInt("actual")));
            }
            if(tag.contains("rpm")){
                tip.add(Component.translatable("machine.tsuengineering.shaft",value(tag,"rpm"),value(tag,"actual")));
                tip.add(Component.translatable("machine.tsuengineering.power",value(tag,"requested"),value(tag,"available")));
            }
        }
    }
}
