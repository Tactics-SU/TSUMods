package dk.blueprint;

import com.direwolf20.buildinggadgets2.common.capabilities.EnergyStorageItemstack;
import com.direwolf20.buildinggadgets2.common.items.GadgetCopyPaste;
import com.direwolf20.buildinggadgets2.common.worlddata.BG2Data;
import com.direwolf20.buildinggadgets2.setup.BG2DataComponents;
import com.direwolf20.buildinggadgets2.setup.ModSetup;
import com.direwolf20.buildinggadgets2.setup.Registration;
import com.direwolf20.buildinggadgets2.util.GadgetNBT;
import com.direwolf20.buildinggadgets2.util.context.ItemActionContext;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.capabilities.*;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

@Mod(Blueprint.ID)
public final class Blueprint {
    public static final String ID = "blueprint_gadget";

    // Cut-Paste переносит собственные данные блоков и не должен оплачивать их повторно.
    public static boolean supportsPaste(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        return (stack.getItem() instanceof Gadget && Construction.current(stack) == null && !GadgetMode.TERRAIN.matches(stack))
                || stack.is(Registration.CopyPaste_Gadget.get());
    }

    public Blueprint(IEventBus bus, net.neoforged.fml.ModContainer container) {
        BlueprintLog.register(container);
        NeoForge.EVENT_BUS.addListener(CatalogSync::tick);
        NeoForge.EVENT_BUS.addListener((ServerStoppedEvent e) -> CatalogSync.clear());
        var items = DeferredRegister.createItems(ID);
        var gadget = items.register("blueprint_gadget", Gadget::new);
        items.register(bus);
        GadgetRecipe.register(bus);
        NeoForge.EVENT_BUS.addListener(LargePaste::tick);
        NeoForge.EVENT_BUS.addListener(PastePayments::logout);
        NeoForge.EVENT_BUS.addListener((ServerStoppedEvent e) -> LargePaste.clear());
        NeoForge.EVENT_BUS.addListener(DecorPlacement::tick);
        NeoForge.EVENT_BUS.addListener(TerrainFill::tick);
        NeoForge.EVENT_BUS.addListener((ServerStoppedEvent e) -> TerrainFill.clear());
        NeoForge.EVENT_BUS.addListener(PairedBlocks::onClick);
        NeoForge.EVENT_BUS.addListener((ServerStoppedEvent e) -> DecorPlacement.clear());
        if (Rails.enabled()) {
            NeoForge.EVENT_BUS.addListener(Rails::onTrackClick);
            NeoForge.EVENT_BUS.addListener(RailPlacement::tick);
            NeoForge.EVENT_BUS.addListener((ServerStoppedEvent e) -> RailPlacement.clear());
        }
        bus.addListener(
                (BuildCreativeModeTabContentsEvent event) -> {
                    if (event.getTab() != ModSetup.TAB_BUILDINGGADGETS2.get()) return;
                    var stack = new ItemStack(gadget.get());
                    stack.set(BG2DataComponents.FORGE_ENERGY, gadget.get().getEnergyMax());
                    event.accept(stack);
                });
        bus.addListener(
                (RegisterCapabilitiesEvent e) ->
                        e.registerItem(
                                Capabilities.EnergyStorage.ITEM,
                                (stack, ctx) ->
                                        new EnergyStorageItemstack(
                                                gadget.get().getEnergyMax(), stack),
                                gadget.get()));
        bus.addListener(
                (RegisterPayloadHandlersEvent e) -> {
                    var reg = e.registrar("24");
                    reg.playToServer(
                            Request.TYPE,
                            ByteBufCodecs.COMPOUND_TAG.map(Request::new, Request::data),
                            (msg, ctx) -> Library.handle((ServerPlayer) ctx.player(), msg.data()));
                    reg.playToClient(
                            Response.TYPE,
                            ByteBufCodecs.COMPOUND_TAG.map(Response::new, Response::data),
                            (msg, ctx) -> LibraryScreen.receive(msg.data()));
                });
    }

    record Request(CompoundTag data) implements CustomPacketPayload {
        static final Type<Request> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(ID, "request"));

        public Type<Request> type() {
            return TYPE;
        }
    }

    record Response(CompoundTag data) implements CustomPacketPayload {
        static final Type<Response> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(ID, "response"));

        public Type<Response> type() {
            return TYPE;
        }
    }

    public static final class Gadget extends GadgetCopyPaste {
        @Override
        public int getEnergyMax() {
            return (int) Math.min(Integer.MAX_VALUE, (long) super.getEnergyMax()
                    + Registration.Building_Gadget.get().getEnergyMax()
                    + Registration.Exchanging_Gadget.get().getEnergyMax());
        }

        @Override
        public ResourceLocation rotateModes(ItemStack stack) {
            var next = GadgetMode.of(stack).next(stack);
            GadgetNBT.setMode(stack, next);
            return next.getId();
        }

        // PacketCopyCoords вызывает этот метод напрямую, минуя use.
        @Override
        public void buildAndStore(ItemActionContext context, ItemStack stack) {
            if (!GadgetMode.COPYING.matches(stack) || !(context.player() instanceof ServerPlayer)) return;
            // BG2 берёт углы из предмета в руке, а результат пишет по UUID второго аргумента.
            super.buildAndStore(context, GadgetCopy.buffer(stack));
            GadgetCopy.setShape(stack, true, GadgetCopy.shape(stack, false));
        }

        @Override
        public InteractionResultHolder<ItemStack> use(
                Level level, Player player, InteractionHand hand) {
            ItemStack stack = player.getItemInHand(hand);
            return switch (GadgetMode.of(stack)) {
                case BUILDING -> Registration.Building_Gadget.get().use(level, player, hand);
                case EXCHANGING -> exchange(level, player, hand, stack);
                case COPYING -> super.use(level, player, hand);
                case TERRAIN -> TerrainMode.use(player, stack);
                case BLUEPRINTS -> useBlueprint(level, player, hand, stack);
            };
        }

        // BG2 отменяет замену и строительство по-разному. Режим мог измениться после действия.
        private static final String EXCHANGES = "blueprint_exchange_undo";

        private InteractionResultHolder<ItemStack> exchange(
                Level level, Player player, InteractionHand hand, ItemStack stack) {
            var before = GadgetNBT.peekUndoList(stack);
            var result = Registration.Exchanging_Gadget.get().use(level, player, hand);
            if (level.isClientSide()) return result;
            var id = GadgetNBT.peekUndoList(stack);
            if (id == null || id.equals(before)) return result;
            var history = GadgetNBT.getUndoList(stack);
            CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> {
                var old = tag.getCompound(EXCHANGES);
                var kept = new CompoundTag();
                for (var entry : history)
                    if (entry.equals(id) || old.getBoolean(entry.toString())) kept.putBoolean(entry.toString(), true);
                tag.put(EXCHANGES, kept);
            });
            return result;
        }

        @Override public void undo(Level level, Player player, ItemStack stack) {
            if (player instanceof ServerPlayer sp && (LargePaste.cancel(sp, stack) || RailChunks.cancel(sp, stack))) return;
            var id = GadgetNBT.peekUndoList(stack);
            if (id != null && player instanceof ServerPlayer owner && Rails.enabled()
                    && !RailPlacement.undo(owner, id)) return;
            if (id != null && stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY)
                    .copyTag().getCompound(EXCHANGES).getBoolean(id.toString()))
                Registration.Exchanging_Gadget.get().undo(level, player, stack);
            else super.undo(level, player, stack);
        }

        private InteractionResultHolder<ItemStack> useBlueprint(
                Level level, Player player, InteractionHand hand, ItemStack stack) {
            if (player.isShiftKeyDown()
                    && !GadgetNBT.getSetting(stack, GadgetNBT.ToggleableSettings.BIND.getName())) {
                if (player instanceof ServerPlayer sp)
                    Library.open(sp, stack, LibraryMode.forHand(hand).id);
                return InteractionResultHolder.success(stack);
            }
            if (!player.isShiftKeyDown()
                    && player instanceof ServerPlayer sp
                    && (!Library.active(stack)
                            || BG2Data.get(sp.server.overworld())
                                            .getCopyPasteList(GadgetNBT.getUUID(stack), false)
                                    == null)) return InteractionResultHolder.fail(stack);
            return super.use(level, player, hand);
        }
    }
}
