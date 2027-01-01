package su.tactics.drones;

import java.util.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.neoforged.neoforge.energy.IEnergyStorage;
import top.theillusivec4.curios.api.CuriosApi;
import static su.tactics.drones.TSUDrones.*;

final class Station implements IEnergyStorage {
    private final ItemStack stack;
    Station(ItemStack stack) { this.stack=stack; }
    static Station worn(ServerPlayer p) {
        return CuriosApi.getCuriosInventory(p).flatMap(h->h.findFirstCurio(STATION.get()))
            .map(r->new Station(r.stack())).orElse(null);
    }
    boolean same(Station s) { return s!=null && s.stack==stack; }
    private CompoundTag data() {
        return stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag().getCompound(ID);
    }
    private void save(CompoundTag t) {
        CustomData.update(DataComponents.CUSTOM_DATA,stack,root->root.put(ID,t));
    }
    int[] batteries() { return data().getIntArray("cells"); }
    int size() { return batteries().length; }
    String status() {
        return getEnergyStored()+"/"+getMaxEnergyStored()+" FE · "+size()+" дронов "+Arrays.toString(batteries());
    }
    boolean install(ServerPlayer p) {
        var t=data();
        int[] cells=t.getIntArray("cells");
        if (cells.length>=LIMIT.get()) return false;
        for (ItemStack item:p.getInventory().items) if (Building.plain(item,DRONE.get())) {
            t.putIntArray("cells",Arrays.copyOf(cells,cells.length+1));
            save(t);
            item.shrink(1);
            p.getInventory().setChanged();
            return true;
        }
        return false;
    }
    boolean remove(ServerPlayer p) {
        var t=data();
        int[] cells=t.getIntArray("cells");
        if (cells.length==0) return false;
        int remaining=t.getInt("fe")+cells[cells.length-1];
        // Inventory.add may void overflow in creative. Never remove a docked unit without space.
        var unit=new ItemStack(DRONE.get());
        var inv=p.getInventory();
        if (remaining>getMaxEnergyStored() ||
            (inv.getFreeSlot()<0 && inv.getSlotWithRemainingSpace(unit)<0) || !inv.add(unit)) return false;
        t.putInt("fe",remaining);
        t.putIntArray("cells",Arrays.copyOf(cells,cells.length-1));
        save(t);
        return true;
    }
    void charge(BitSet busy) {
        var t=data();
        int[] cells=t.getIntArray("cells");
        int energy=t.getInt("fe");
        for (int i=0;i<Math.min(cells.length,LIMIT.get()) && energy>0;i++) {
            if (busy.get(i)) continue;
            int n=Math.min(energy,Math.min(RATE.get(),Math.max(0,COST.get()-cells[i])));
            cells[i]+=n;
            energy-=n;
        }
        if (energy!=t.getInt("fe")) {
            t.putInt("fe",energy);
            t.putIntArray("cells",cells);
            save(t);
        }
    }
    boolean launch(int index) {
        var t=data();
        int[] cells=t.getIntArray("cells");
        if (index>=cells.length || cells[index]<COST.get()) return false;
        cells[index]-=COST.get();
        t.putIntArray("cells",cells);
        save(t);
        return true;
    }
    @Override public int getEnergyStored() { return data().getInt("fe"); }
    @Override public int getMaxEnergyStored() { return CAPACITY.get(); }
    @Override public boolean canExtract() { return false; }
    @Override public boolean canReceive() { return true; }
    @Override public int extractEnergy(int amount,boolean simulate) { return 0; }
    @Override public int receiveEnergy(int amount,boolean simulate) {
        var t=data();
        int energy=t.getInt("fe");
        int accepted=Math.max(0,Math.min(amount,getMaxEnergyStored()-energy));
        if (!simulate && accepted>0) {
            t.putInt("fe",energy+accepted);
            save(t);
        }
        return accepted;
    }
}
