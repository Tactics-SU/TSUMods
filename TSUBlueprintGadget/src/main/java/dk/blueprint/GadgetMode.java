package dk.blueprint;

import com.direwolf20.buildinggadgets2.common.items.BaseGadget;
import com.direwolf20.buildinggadgets2.setup.BG2DataComponents;
import com.direwolf20.buildinggadgets2.util.GadgetNBT;
import com.direwolf20.buildinggadgets2.util.modes.BaseMode;
import com.direwolf20.buildinggadgets2.util.modes.Copy;
import com.direwolf20.buildinggadgets2.util.modes.Paste;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

public enum GadgetMode {
    BLUEPRINTS("blueprintMode"),
    COPYING("g.copy"),
    BUILDING("buildingMode"),
    EXCHANGING("g.exchange"),
    TERRAIN("terrain.title");

    static final String OP = "gMode";
    final String label;

    GadgetMode(String label) {
        this.label = label;
    }

    private static final String COPY_ID = new Copy().getId().toString();

    static GadgetMode of(ItemStack stack) {
        if (TerrainMode.INSTANCE.getId().toString().equals(stack.get(BG2DataComponents.GADGET_MODE))) return TERRAIN;
        if (COPY_ID.equals(stack.getOrDefault(BG2DataComponents.GADGET_MODE, ""))) return COPYING;
        var mode = Construction.current(stack);
        if (mode == null) return BLUEPRINTS;
        return mode.isExchanging ? EXCHANGING : BUILDING;
    }

    public boolean matches(ItemStack stack) {
        return stack.getItem() instanceof Blueprint.Gadget && of(stack) == this;
    }

    BaseMode selected(ItemStack stack) {
        return switch (this) {
            case BLUEPRINTS -> new Paste();
            case COPYING -> new Copy();
            case TERRAIN -> TerrainMode.INSTANCE;
            case BUILDING, EXCHANGING -> Construction.lastShape(stack, this == EXCHANGING);
        };
    }

    BaseMode next(ItemStack stack) {
        return values()[(ordinal() + 1) % values().length].selected(stack);
    }

    CompoundTag request(BaseMode shape, boolean library) {
        var tag = new CompoundTag();
        tag.putString("op", OP);
        tag.putString("mode", name());
        if (shape != null) tag.putString("shape", shape.getId().toString());
        if (library) tag.putBoolean("library", true);
        return tag;
    }

    private BaseMode resolve(ItemStack tool, String id) {
        if (id.isEmpty()) return selected(tool);
        return switch (this) {
            case BUILDING, EXCHANGING -> Construction.lookup(this == EXCHANGING, id);
            case BLUEPRINTS, COPYING, TERRAIN -> null;
        };
    }

    static void handle(ServerPlayer player, CompoundTag request) {
        var tool = BaseGadget.getGadget(player);
        if (!(tool.getItem() instanceof Blueprint.Gadget) || player.containerMenu != player.inventoryMenu
                || !player.isAlive() || player.isSpectator()) return;
        String requested = request.getString("mode");
        boolean tab = requested.equals(COPYING.name()) && request.getString("shape").isEmpty();
        if (tab && (GadgetCopy.direct(tool) || COPYING.matches(tool))) return;
        if (requested.equals(GadgetCopy.COPY)) {
            if (!GadgetCopy.direct(tool)) return;
            requested = COPYING.name();
        }
        if (requested.equals(GadgetCopy.PASTE) && !COPYING.matches(tool)) return;
        if (requested.equals(GadgetCopy.PASTE) || tab && GadgetCopy.prefersPaste(tool)) {
            if (!GadgetCopy.paste(player, tool)) {
                player.displayClientMessage(net.minecraft.network.chat.Component.translatable("bp.g.noCopy"), true);
                if (!tab) return;
                GadgetNBT.setMode(tool, new Copy());
            } else {
                GadgetNBT.setMode(tool, new Paste());
                player.displayClientMessage(net.minecraft.network.chat.Component.translatable("bp.placeCopy"), true);
            }
            GadgetNBT.clearAnchorPos(tool);
            player.containerMenu.broadcastChanges();
            return;
        }
        for (var target : values()) {
            if (!target.name().equals(requested)) continue;
            var mode = target.resolve(tool, request.getString("shape"));
            if (mode == null) return;
            if (target == BLUEPRINTS) GadgetCopy.restore(tool);
            if (target != of(tool)) GadgetNBT.clearAnchorPos(tool);
            GadgetNBT.setMode(tool, mode);
            player.containerMenu.broadcastChanges();
            if (target == BLUEPRINTS && request.getBoolean("library"))
                Library.open(player, tool, (tool == player.getMainHandItem()
                        ? LibraryMode.MAIN_HAND : LibraryMode.OFF_HAND).id);
            return;
        }
    }
}
