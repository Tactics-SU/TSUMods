package dk.blueprint;

import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import java.util.Map;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SignBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.fml.ModList;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Дополнительные поля принадлежат ячейке, а не палитре: одинаковые каркасы
 * рядом могут иметь разные покрытия. Произвольный NBT блоков не копируется. */
public final class DecorCell extends LootCell {
    static final BlockState EMPTY = Blocks.AIR.defaultBlockState();
    final BlockState first;
    final BlockState second;
    final List<String> lines;
    final SignFinish front, back;
    final Map<ResourceLocation, Block> parts;

    DecorCell(StatePos cell, Map<ResourceLocation, Block> parts) {
        super(cell);
        this.parts = Map.copyOf(parts);
        first = DomumDecor.surface(state, parts);
        second = EMPTY;
        lines = List.of();
        front = back = SignFinish.PLAIN;
    }

    DecorCell(StatePos cell, BlockState first, BlockState second, List<String> lines) {
        this(cell, first, second, lines, SignFinish.PLAIN, SignFinish.PLAIN);
    }

    DecorCell(StatePos cell, BlockState first, BlockState second, List<String> lines,
            SignFinish front, SignFinish back) {
        super(cell);
        this.front = front;
        this.back = back;
        this.first = first;
        this.second = second;
        this.lines = List.copyOf(lines);
        parts = Map.of();
    }

    static boolean framed(BlockState state) {
        return BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace().equals("framedblocks")
                && ModList.get().isLoaded("framedblocks");
    }

    public static boolean copycat(BlockState state) {
        return BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace().equals("copycats")
                && ModList.get().isLoaded("copycats") && CopycatDecor.single(state);
    }

    static StatePos read(StatePos cell, BlockEntity entity, ServerPlayer player) {
        if (domum(cell.state)) return DomumDecor.capture(cell, entity);
        if (entity instanceof SignBlockEntity sign && cell.state.getBlock() instanceof SignBlock) {
            var text = new ArrayList<String>(8);
            for (var side : List.of(sign.getFrontText(), sign.getBackText()))
                for (var line : side.getMessages(player.isTextFilteringEnabled()))
                    text.add(line.getString(384));
            var front = SignFinish.of(sign.getFrontText());
            var back = SignFinish.of(sign.getBackText());
            if (!front.equals(SignFinish.PLAIN) || !back.equals(SignFinish.PLAIN)
                    || text.stream().anyMatch(s -> !s.isEmpty()))
                return new DecorCell(cell, EMPTY, EMPTY, text, front, back);
        }
        if (framed(cell.state)) return FrameDecor.capture(cell, entity);
        if (copycat(cell.state)) return CopycatDecor.capture(cell, entity);
        return cell;
    }

    public static StatePos duplicate(StatePos original) {
        if (original instanceof FillCell) return new FillCell(original);
        var cell = original instanceof LootCell l ? new LootCell(l)
                : new StatePos(original.state, original.pos.immutable());
        return original instanceof DecorCell d ? d.at(cell) : cell;
    }

    static boolean domum(BlockState state) {
        return BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace().equals("domum_ornamentum")
                && ModList.get().isLoaded("domum_ornamentum");
    }

    static boolean domumItem(ItemStack stack) {
        return !stack.isEmpty() && BuiltInRegistries.ITEM.getKey(stack.getItem()).getNamespace().equals("domum_ornamentum")
                && ModList.get().isLoaded("domum_ornamentum");
    }

    public static boolean sameFinish(ItemStack a, ItemStack b) {
        return !domumItem(a) || ItemStack.isSameItemSameComponents(a, b);
    }

    DecorCell at(StatePos target) {
        return parts.isEmpty() ? new DecorCell(target, first, second, lines, front, back) : new DecorCell(target, parts);
    }

    DecorCell rotate(StatePos target) {
        if (framed(state)) target = new StatePos(BlueprintTransform.RIGHT.state(state), target.pos);
        return transformed(target, BlueprintTransform.RIGHT::state);
    }

    DecorCell transformed(StatePos target, java.util.function.UnaryOperator<BlockState> transform) {
        if (!parts.isEmpty()) return at(target);
        boolean swap = framed(state) && FrameDecor.swaps(state, target.state, transform);
        return new DecorCell(target, transform.apply(swap ? second : first),
                transform.apply(swap ? first : second), lines, front, back);
    }

    void materials(Consumer<BlockState> consumer) {
        if (!parts.isEmpty()) return;
        if (!first.isAir()) consumer.accept(first);
        if (!second.isAir()) consumer.accept(second);
    }

    void signItems(Consumer<net.minecraft.world.item.Item> add) {
        front.items(add);
        back.items(add);
    }

    List<ItemStack> cost() {
        var items = new ArrayList<ItemStack>();
        materials(s -> {
            var item = s.getBlock().asItem();
            if (!items.isEmpty() && items.getFirst().is(item)) items.getFirst().grow(1);
            else items.add(new ItemStack(item));
        });
        signItems(item -> {
            for (var stack : items) if (stack.is(item)) {
                stack.grow(1);
                return;
            }
            items.add(new ItemStack(item));
        });
        return items;
    }

    boolean canApply(BlockEntity entity) {
        if (entity == null || !entity.getBlockState().is(state.getBlock())) return false;
        if (!parts.isEmpty()) return DomumDecor.canApply(this, entity);
        if (!lines.isEmpty()) return entity instanceof SignBlockEntity sign && !sign.isWaxed()
                && blank(sign.getFrontText()) && blank(sign.getBackText());
        if (framed(state)) return FrameDecor.canApply(this, entity);
        return copycat(state) && CopycatDecor.canApply(this, entity);
    }

    private static boolean blank(SignText side) {
        for (var line : side.getMessages(false)) if (!line.getString().isEmpty()) return false;
        return true;
    }

    void apply(BlockEntity entity) {
        if (entity instanceof SignBlockEntity sign) {
            for (int face = 0; face < 2; face++) {
                var text = new SignText();
                for (int i = 0; i < 4; i++)
                    text = text.setMessage(i, Component.literal(lines.get(4 * face + i)));
                sign.setText((face == 0 ? front : back).apply(text), face == 0);
            }
        } else if (!parts.isEmpty()) DomumDecor.apply(this, entity);
        else if (framed(state)) FrameDecor.apply(this, entity);
        else CopycatDecor.apply(this, entity);
        entity.setChanged();
    }
}
