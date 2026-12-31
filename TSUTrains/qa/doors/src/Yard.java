package dk.trains.wagon.infrastructure;

import com.simibubi.create.content.trains.track.TrackBlock;

import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.fluids.FluidStack;

final class Yard extends Loop06 {
    private static int shot;

    static void client(Minecraft mc, int n) {
        if (n > 0 && n % 20 < 4) {
            System.out.println("YARD fps " + n + " " + mc.getFps());
        }
        if (n > 230 && shot == 0 || n > 490 && shot == 1) {
            Screenshot.grab(
                    mc.gameDirectory,
                    "yard-" + (++shot) + ".png",
                    mc.getMainRenderTarget(),
                    System.out::println);
        }
        if (n > 530) {
            mc.stop();
        }
    }

    static void tick(ServerLevel l, ServerPlayer pl, int n) throws Exception {
        if (n == 275) {
            pl.setGameMode(GameType.CREATIVE);
        }
        if (n == 5) {
            base = new BlockPos(0, -59, 0);
            pl.setGameMode(GameType.CREATIVE);
            pl.teleportTo(l, 0, 22, 71, 180, 53);
        }
        if (n >= 25 && n < 45 || n >= 275 && n < 295) {
            int i = n < 45 ? n - 25 : n - 255;
            int x = (i / 5 * 3 + 4) % 8 * 8 - 28, z = i % 5 * 22 - 54;
            place(l, pl, i, x, z, false);
            if (i == 19 || i == 39) {
                System.out.println("YARD loaded " + (i + 1));
            }
        }
        if (n == 46 || n == 296) {
            pl.setGameMode(GameType.SPECTATOR);
            pl.teleportTo(l, 0, 22, 71, 180, 53);
        }
        if (n == 250 || n == 510) {
            System.out.println(
                    "YARD ms " + n + " " + l.getServer().getAverageTickTimeNanos() / 1e6);
        }
    }

    static void place(ServerLevel l, ServerPlayer pl, int i, int x, int z, boolean loco)
            throws Exception {
        var t = (TrackBlock) BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:track"));
        for (int j = 0; j < 20; j++) {
            line(l, t, x, z + j, true, false);
        }
        var first = base.offset(x, 1, z + 3);
        var reg = l.registryAccess().lookupOrThrow(Registries.BLOCK);
        var bogey =
                BlockStateParser.parseForBlock(reg, "create:small_bogey[axis=z]", false)
                        .blockState();
        l.setBlock(first, bogey, 2);
        l.setBlock(first.south(13), bogey, 2);
        var stack =
                loco
                        ? Stock.FRONT_DIESEL.item.get().getDefaultInstance()
                        : new Sections(Sections.initial()).item();
        if (!loco) {
            CargoEngine.shape(stack, (i & 1) == 0);
        }
        var hand = InteractionHand.MAIN_HAND;
        pl.setItemInHand(hand, stack);
        var hit = new BlockHitResult(Vec3.atCenterOf(first), Direction.UP, first, false);
        if (!stack.useOn(new UseOnContext(pl, hand, hit)).consumesAction()) {
            throw new IllegalStateException("yard placement " + i);
        }
        if (loco) {
            return;
        }
        int loaded = 0;
        for (int j = 0; j < 20; j++) {
            var be = l.getBlockEntity(base.offset(x, 2, z + j));
            if (be instanceof Goods.Store g) {
                for (int k = 0; k < g.load.getSlots(); k++) {
                    g.load.setStackInSlot(k, new ItemStack(Items.DIAMOND, 64));
                }
            } else if (be instanceof Bin.Store b) {
                b.load.setStackInSlot(0, new ItemStack(Items.STONE, b.load.limit));
            } else if (be instanceof Battery.Store b) {
                b.set(b.capacity());
            } else if (be instanceof Vessel.Tank v) {
                v.getTankInventory()
                        .setFluid(new FluidStack(Fluids.WATER, v.getTankInventory().getCapacity()));
            } else {
                continue;
            }
            loaded++;
        }
        if (loaded != 4) {
            throw new IllegalStateException("yard cargo " + loaded);
        }
    }
}
