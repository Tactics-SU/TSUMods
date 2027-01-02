package tsu.geology.mod;

import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.CustomData;
import net.neoforged.neoforge.energy.IEnergyStorage;

final class GpItem extends Item {
    static final int MAX=100000;
    static volatile Runnable display=()->{};
    @Override public net.minecraft.world.InteractionResultHolder<ItemStack> use(net.minecraft.world.level.Level level,net.minecraft.world.entity.player.Player player,net.minecraft.world.InteractionHand hand){
        if(level.isClientSide)display.run();
        return net.minecraft.world.InteractionResultHolder.sidedSuccess(player.getItemInHand(hand),level.isClientSide);
    }
    GpItem(){super(new Properties().stacksTo(1));}
    private static CompoundTag data(ItemStack s){return s.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag();}
    static int target(ItemStack s){var d=data(s);if(d.contains("gpWaypoint2",4))return 1024+Detail.AREA/2;return d.hasUUID("gpStation")&&d.contains("gpTarget")?Math.clamp(d.getInt("gpTarget"),-1,1023+Detail.AREA):-1;}
    static int mode(ItemStack s){return Signal.mode(data(s));}
    static boolean inventory(ItemStack s){return data(s).getBoolean("gpInventory");}
    static int threshold(ItemStack s){return 10*(1+Math.floorMod(data(s).getInt("gpThreshold"),10));}
    static boolean muted(ItemStack s){return data(s).getBoolean("gpMute");}
    static int charge(ItemStack s){var d=data(s);return d.contains("gpFE")?Math.clamp(d.getInt("gpFE"),0,MAX):MAX;}
    static void charge(ItemStack s,int value){CustomData.update(DataComponents.CUSTOM_DATA,s,d->d.putInt("gpFE",Math.clamp(value,0,MAX)));}
    static void control(ItemStack s,int action){
        CustomData.update(DataComponents.CUSTOM_DATA,s,d->{
            switch(action){
                case 0,3 -> Signal.cycle(d,action==0?1:-1);
                case 4 -> {if(Signal.mode(d)==Signal.ANY)d.putInt("gpThreshold",threshold(s)/10%10);}
                case 5 -> d.putBoolean("gpInventory",!inventory(s));
                case 2 -> d.putBoolean("gpMute",!muted(s));
            }
        });
    }
    @Override public boolean shouldCauseReequipAnimation(ItemStack a,ItemStack b,boolean changed){return changed||a.getItem()!=b.getItem();}
    @Override public boolean isBarVisible(ItemStack s){return charge(s)<MAX;}
    @Override public int getBarWidth(ItemStack s){return Math.round(13f*charge(s)/MAX);}
    @Override public int getBarColor(ItemStack s){return 0x77ffce;}
    record Battery(ItemStack stack) implements IEnergyStorage {
        public int getEnergyStored(){return charge(stack);}
        public int getMaxEnergyStored(){return MAX;}
        public boolean canReceive(){return true;}
        public boolean canExtract(){return false;}
        public int extractEnergy(int amount,boolean simulate){return 0;}
        public int receiveEnergy(int amount,boolean simulate){
            int old=charge(stack),n=Math.clamp(amount,0,MAX-old);
            if(!simulate&&n>0)charge(stack,old+n);
            return n;
        }
    }
}
