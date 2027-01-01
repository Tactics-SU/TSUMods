package dk.blueprint;

import com.direwolf20.buildinggadgets2.client.screen.ModeRadialMenu;
import com.direwolf20.buildinggadgets2.common.items.BaseGadget;
import net.minecraft.ChatFormatting;
import net.minecraft.client.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.*;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.network.PacketDistributor;

import org.lwjgl.glfw.GLFW;

@EventBusSubscriber(modid = Blueprint.ID, value = Dist.CLIENT)
final class ClientKeys {
    private static final KeyMapping OPEN =
            new KeyMapping(
                    "key.blueprint_gadget.open", GLFW.GLFW_KEY_UNKNOWN, "key.categories.gameplay");
    private static final KeyMapping NEXT =
            new KeyMapping(
                    "key.blueprint_gadget.next", GLFW.GLFW_KEY_UNKNOWN, "key.categories.gameplay");

    @EventBusSubscriber(modid = Blueprint.ID, value = Dist.CLIENT)
    static class Registration {
        @SubscribeEvent
        static void fillMarker(ModelEvent.RegisterAdditional event) {
            event.register(FillMarker.ID);
            event.register(FillMarker.OCCUPIED);
        }

        @SubscribeEvent
        static void models(net.neoforged.fml.event.lifecycle.FMLClientSetupEvent event) {
            event.enqueueWork(() -> {
                var id = net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(Blueprint.ID, Blueprint.ID);
                var item = net.minecraft.core.registries.BuiltInRegistries.ITEM.get(id);
                net.minecraft.client.renderer.item.ItemProperties.register(item, id.withPath("exchanging"),
                        (stack, level, player, seed) -> GadgetMode.EXCHANGING.matches(stack) ? 1f : 0f);
                net.minecraft.client.renderer.item.ItemProperties.register(item, id.withPath("building"),
                        (stack, level, player, seed) -> GadgetMode.BUILDING.matches(stack) ? 1f : 0f);
                net.minecraft.client.renderer.item.ItemProperties.register(item, id.withPath("copying"),
                        (stack, level, player, seed) -> GadgetMode.COPYING.matches(stack) ? 1f : 0f);
                net.minecraft.client.renderer.item.ItemProperties.register(item, id.withPath("terrain"),
                        (stack, level, player, seed) -> GadgetMode.TERRAIN.matches(stack) ? 1f : 0f);
            });
        }

        @SubscribeEvent
        static void keys(RegisterKeyMappingsEvent event) {
            event.register(OPEN);
            event.register(NEXT);
        }
    }

    @SubscribeEvent
    static void pencil(ScreenEvent.Opening event) {
        var player = Minecraft.getInstance().player;
        if (player == null) return;
        var tool = BaseGadget.getGadget(player);
        if (event.getNewScreen() instanceof ModeRadialMenu && tool.getItem() instanceof Blueprint.Gadget) {
            event.setNewScreen(GadgetScreen.open(tool));
            return;
        }
        boolean paste = event.getNewScreen() instanceof com.direwolf20.buildinggadgets2.client.screen.PasteGUI;
        if (!paste && !(event.getNewScreen() instanceof com.direwolf20.buildinggadgets2.client.screen.CopyGUI)) return;
        if (paste) {
            if (AxisLocks.supports(tool)) event.setNewScreen(new OffsetScreen(tool));
        } else if (Blueprint.supportsPaste(tool) && com.direwolf20.buildinggadgets2.util.GadgetNBT.getMode(tool)
                instanceof com.direwolf20.buildinggadgets2.util.modes.Copy)
            event.setNewScreen(new BoundsScreen(tool));
    }

    @SubscribeEvent
    static void locks(RenderGuiEvent.Post event) {
        AxisHud.hud(event.getGuiGraphics());
    }

    @SubscribeEvent
    static void chat(ClientChatReceivedEvent.Player event) {
        String text = event.getPlayerChatMessage().signedContent().strip();
        if (text.length() > 256 || !ShareCode.looksLike(text)) return;
        var link =
                Component.translatable("bp.copyLink")
                        .withStyle(
                                style ->
                                        style.withColor(ChatFormatting.AQUA)
                                                .withUnderlined(true)
                                                .withClickEvent(
                                                        new ClickEvent(
                                                                ClickEvent.Action.COPY_TO_CLIPBOARD,
                                                                text)));
        event.setMessage(event.getMessage().copy().append(" ").append(link));
    }

    @SubscribeEvent
    static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (mc.screen != null
                || mc.player == null
                || !(mc.player.getMainHandItem().getItem() instanceof Blueprint.Gadget)) return;
        boolean library = GadgetMode.BLUEPRINTS.matches(mc.player.getMainHandItem());
        if (OPEN.consumeClick() && library) request("open");
        if (NEXT.consumeClick() && library) request("next");
    }

    @SubscribeEvent
    static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        ClientCatalog.disconnect();
    }

    static void sync(CompoundTag message) {
        var mc = Minecraft.getInstance();
        var connection = mc.getConnection();
        if (connection == null || mc.player == null || mc.getSingleplayerServer() == null
                && mc.getCurrentServer() == null || !message.hasUUID("library")) {
            return;
        }
        var directory = libraryDirectory(mc, message.getUUID("library"));
        ClientCatalog.receive(directory, message, reply -> mc.execute(() -> {
            if (mc.getConnection() == connection) {
                PacketDistributor.sendToServer(new Blueprint.Request(reply));
            }
        }));
    }

    static java.nio.file.Path libraryDirectory(Minecraft mc, java.util.UUID library) {
        var local = mc.getSingleplayerServer();
        var remote = mc.getCurrentServer();
        String scope = local == null ? "server/" + remote.ip
                : "world/" + local.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT)
                        .toAbsolutePath().normalize();
        var server = java.util.UUID.nameUUIDFromBytes(scope.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        return mc.gameDirectory.toPath().resolve(Blueprint.ID).resolve("libraries")
                .resolve(server.toString()).resolve(mc.player.getUUID().toString())
                .resolve(library.toString());
    }

    static void request(String op) {
        var tag = new CompoundTag();
        tag.putString("op", op);
        PacketDistributor.sendToServer(new Blueprint.Request(tag));
    }
}
