package dk.blueprint;

import com.direwolf20.buildinggadgets2.util.GadgetNBT;
import com.direwolf20.buildinggadgets2.util.VectorHelper;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.HitResult;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.UUID;

public final class TerrainScreen extends GadgetScreen {
    private final CopyBounds bounds;
    private final UUID request = UUID.randomUUID();
    private CompoundTag quote;
    private int[] tops;
    private boolean sent;
    private boolean stone;
    private int age;

    TerrainScreen(ItemStack stack) {
        super(stack);
        bounds = TerrainMode.bounds(stack, Minecraft.getInstance().player);
        stone = TerrainMode.stoneOnly(stack);
    }

    private static Component text(String key) { return Component.translatable("bp.terrain." + key); }
    private boolean ready() { return !bounds.end().equals(GadgetNBT.nullPos); }

    @Override protected void init() {
        super.init();
        int x = width/2 - 144, y = height - 31;
        var soil = addRenderableWidget(new RadialButton(x, y-105, 142, text("soil"), b -> choose(false)));
        soil.item = new ItemStack(Blocks.DIRT);
        soil.lit = () -> !stone;
        var rock = addRenderableWidget(new RadialButton(x+146, y-105, 142, text("stone"), b -> choose(true)));
        rock.item = new ItemStack(Blocks.COBBLESTONE);
        rock.lit = () -> stone;
        addRenderableWidget(new RadialButton(x, y, ready() ? 128 : 288, text(ready() ? "reselect" : "select"), b -> onClose()));
        if (!ready()) return;
        var fill = addRenderableWidget(new RadialButton(x+136, y, 152, text("apply"), b -> {
            if (tops != null && GadgetMode.TERRAIN.matches(tool())) sendTerrain();
            onClose();
        }));
        fill.active = tops != null;
        fill.primary = fill.active;
        if (!sent) {
            sent = true;
            sendTerrain();
        }
    }

    private void choose(boolean value) {
        if (stone == value || !GadgetMode.TERRAIN.matches(tool())) return;
        stone = value;
        var tag = new CompoundTag();
        tag.putString("op", TerrainFill.OP);
        tag.putBoolean("setStone", stone);
        PacketDistributor.sendToServer(new Blueprint.Request(tag));
    }

    private void sendTerrain() {
        var tag = new CompoundTag();
        tag.putString("op", TerrainFill.OP);
        tag.putUUID(TerrainFill.OP, request);
        tag.putLong("a", bounds.start().asLong());
        tag.putLong("b", bounds.end().asLong());
        tag.putString("dimension", minecraft.level.dimension().location().toString());
        if (quote != null) {
            tag.putUUID("confirm", quote.getUUID("confirm"));
            tag.putBoolean("stone", stone);
        }
        PacketDistributor.sendToServer(new Blueprint.Request(tag));
    }

    void receiveTerrain(CompoundTag data) {
        if (!request.equals(data.getUUID(TerrainFill.OP)) || quote != null) return;
        quote = data;
        if (data.hasUUID("confirm")) tops = data.getIntArray("tops");
        rebuildWidgets();
    }

    @Override public void tick() {
        super.tick();
        if (minecraft.screen != this) return;
        if (!bounds.equals(TerrainMode.bounds(tool(), minecraft.player))) { onClose(); return; }
        if (ready() && ++age == 1200) {
            tops = null;
            quote = new CompoundTag();
            quote.putString("error", "expired");
            rebuildWidgets();
        }
    }

    @Override public void render(GuiGraphics g, int mx, int my, float tick) {
        int x = width/2-144, y = height-160;
        panel(g, x-8, y-6, 304, 160);
        g.renderItem(new ItemStack(stone ? Blocks.COBBLESTONE : Blocks.GRASS_BLOCK), x, y);
        g.drawString(font, text("smooth"), x+21, y+4, 0xff9affed);
        if (ready()) {
            String size = bounds.size(Direction.Axis.X)+" × "+bounds.size(Direction.Axis.Y)+" × "+bounds.size(Direction.Axis.Z);
            g.drawString(font, size, x+288-font.width(size), y+4, 0xffb7d5e5);
        }
        g.fill(x, y+19, x+288, y+20, 0xff38596b);
        y += 26;
        if (tops == null) {
            var hint = !ready() ? Component.translatable(bounds.start().equals(GadgetNBT.nullPos)
                    ? "bp.terrain.guide" : "bp.terrain.guideEnd",
                    com.direwolf20.buildinggadgets2.client.KeyBindings.menuSettings.getTranslatedKeyMessage())
                    : text(quote == null ? "wait" : quote.getString("error"));
            g.drawWordWrap(font, hint, x+2, y+29, 284, 0xfff3ddae);
        } else {
            var cost = quote.getCompound("cost");
            int dirt = cost.getInt("minecraft:dirt"), cobble = cost.getInt("minecraft:cobblestone");
            if (stone) {
                material(g, x, y+24, 288, new ItemStack(Blocks.COBBLESTONE), dirt+cobble);
            } else {
                material(g, x, y+24, 142, new ItemStack(Blocks.DIRT), dirt);
                material(g, x+146, y+24, 142, new ItemStack(Blocks.COBBLESTONE), cobble);
            }
            g.drawString(font, Component.translatable("bp.terrain.total", dirt+cobble, quote.getLong("energy")),
                    x+2, y+51, 0xffffce82);
        }
        g.drawWordWrap(font, text(stone ? "rockLayers" : "layers"), x+2, y+71, 284, 0xffc7dce5);
        super.render(g, mx, my, tick);
    }

    private void material(GuiGraphics g, int x, int y, int w, ItemStack stack, int count) {
        g.fill(x,y,x+w,y+21,0xff203b4e);
        g.renderItem(stack,x+2,y+2);
        String amount = "× " + count;
        g.drawString(font, font.plainSubstrByWidth(stack.getHoverName().getString(), w-27-font.width(amount)),
                x+21,y+6,0xffedf5fa);
        g.drawString(font, amount, x+w-5-font.width(amount), y+6, 0xff9affed);
    }

    public static void preview(PoseStack pose, Player player, ItemStack stack) {
        var mc = Minecraft.getInstance();
        var box = TerrainMode.bounds(stack, player);
        if (box.start().equals(GadgetNBT.nullPos)) return;
        if (box.end().equals(GadgetNBT.nullPos)) {
            var hit = VectorHelper.getLookingAt(player, stack);
            box = new CopyBounds(box.start(), hit.getType() == HitResult.Type.BLOCK ? hit.getBlockPos() : box.start());
        }
        var camera = mc.gameRenderer.getMainCamera().getPosition();
        pose.pushPose();
        pose.translate(-camera.x, -camera.y, -camera.z);
        BoundsPreview.draw(pose, box, null, 0);
        if (mc.screen instanceof TerrainScreen screen && screen.tops != null && screen.bounds.equals(box))
            BoundsPreview.terrain(pose, BlockPos.min(box.start(),box.end()), box.size(Direction.Axis.X), screen.tops);
        pose.popPose();
    }
}
