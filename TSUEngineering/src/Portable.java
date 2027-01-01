package su.tactics.engineering.api;

import java.util.List;
import net.minecraft.core.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.*;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;

/** A single local payload. Never serialize the whole BE, ownership, facing or links. */
public interface Portable {
    String KEY="tsuengineering:local";
    CompoundTag packLocal(HolderLookup.Provider access);
    void restoreLocal(CompoundTag data, HolderLookup.Provider access);

    static ItemStack pack(BlockEntity be) {
        if (!(be instanceof Portable part) || be.getLevel()==null) return ItemStack.EMPTY;
        var stack=new ItemStack(be.getBlockState().getBlock());
        var data=part.packLocal(be.getLevel().registryAccess());
        if (!data.isEmpty()) {
            data.putInt("version",1);
            var root=new CompoundTag();
            root.put(KEY,data);
            stack.set(DataComponents.CUSTOM_DATA,CustomData.of(root));
        }
        return stack;
    }
    static List<ItemStack> drops(List<ItemStack> drops,LootParams.Builder ctx) {
        var packed=pack(ctx.getOptionalParameter(LootContextParams.BLOCK_ENTITY));
        if (!packed.has(DataComponents.CUSTOM_DATA)) return drops;
        for(var drop:drops) if(drop.is(packed.getItem()) && drop.getCount()==1) {
            CustomData.update(DataComponents.CUSTOM_DATA,drop,t->t.put(KEY,local(packed)));
            break;
        }
        return drops;
    }
    static void creative(Level level,BlockPos pos,Player p) {
        if (!level.isClientSide && p.getAbilities().instabuild) {
            var stack=pack(level.getBlockEntity(pos));
            if (stack.has(DataComponents.CUSTOM_DATA)) Block.popResource(level,pos,stack);
        }
    }
    static CompoundTag local(ItemStack stack) {
        return stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag().getCompound(KEY);
    }
    static CompoundTag save(NonNullList<ItemStack> items,HolderLookup.Provider access) {
        var tag=new CompoundTag();
        ContainerHelper.saveAllItems(tag,items,false,access);
        return tag;
    }
    static boolean valid(CompoundTag tag,HolderLookup.Provider access) {
        if (tag.getInt("version")!=1 || (tag.contains("Items") && !tag.contains("Items",Tag.TAG_LIST))) return false;
        int seen=0;
        var list=tag.getList("Items",Tag.TAG_COMPOUND);
        if (list.size()>9 || (tag.get("Items") instanceof ListTag raw && raw.size()!=list.size())) return false;
        for (int i=0;i<list.size();i++) {
            var row=list.getCompound(i);
            int slot=row.getInt("Slot");
            if (!row.contains("Slot",Tag.TAG_BYTE) || slot<0 || slot>=9 || (seen & (1<<slot))!=0) return false;
            seen|=1<<slot;
            var parsed=ItemStack.parse(access,row);
            if (parsed.isEmpty() || parsed.get().isEmpty() || parsed.get().getCount()>parsed.get().getMaxStackSize()) return false;
        }
        return true;
    }
    final class Item extends BlockItem {
        public Item(Block block) { super(block,new Properties().stacksTo(1)); }
        @Override public InteractionResult place(BlockPlaceContext c) {
            var stack=c.getItemInHand();
            var custom=stack.get(DataComponents.CUSTOM_DATA);
            if (custom==null || !custom.contains(KEY)) return super.place(c);
            if (stack.getCount()!=1 || !valid(local(stack),c.getLevel().registryAccess())) return InteractionResult.FAIL;
            var result=super.place(c);
            // Creative restores stack counts. Never leave filled data on the reusable item.
            if (result.consumesAction() && c.getPlayer()!=null && c.getPlayer().getAbilities().instabuild)
                CustomData.update(DataComponents.CUSTOM_DATA,stack,t->t.remove(KEY));
            return result;
        }
    }
}
