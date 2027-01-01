package su.tactics.frontier;

import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.fml.loading.FMLPaths;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import su.tactics.tsubiters.api.Assault;
import tsu.geology.mod.api.GroundPulse;

/** Dedicated-server stage controller. Installed only on the isolated scene. */
@Mod(value="tsufrontiercore", dist=Dist.DEDICATED_SERVER)
public final class Frontier {
    private static final Logger LOG = LoggerFactory.getLogger("TSUFrontierCore");
    private Scene<BlockPos> scene = new Scene<>();

    public Frontier() {
        NeoForge.EVENT_BUS.addListener(this::commands);
        NeoForge.EVENT_BUS.addListener(this::pulse);
        NeoForge.EVENT_BUS.addListener(this::started);
        NeoForge.EVENT_BUS.addListener(this::stopped);
    }

    private void stopped(ServerStoppedEvent event) { scene = new Scene<>(); }

    private void started(ServerStartedEvent event) {
        // Explicit per-instance opt-in. Do not load any chunks or schedule an assault at startup.
        var preset = FMLPaths.CONFIGDIR.get().resolve("tsufrontier-playground.txt");
        if (Files.notExists(preset)) return;
        try {
            if (!Files.readString(preset).strip().equals("north-bank-gs-200-v1")) {
                LOG.error("Unknown Playground preset; leaving Frontier OFF");
                return;
            }
        } catch (IOException e) {
            LOG.error("Cannot read Playground preset; leaving Frontier OFF", e);
            return;
        }
        scene.arm(new Scene.Order<>(new BlockPos(-574,71,-600), new BlockPos(-574,72,-677),
                List.of(new BlockPos(-583,73,-678), new BlockPos(-583,73,-683), new BlockPos(-583,73,-673)), 200));
        LOG.info("Frontier Playground {}",scene.status());
    }

    private void commands(RegisterCommandsEvent event) {
        var root = Commands.literal("tsufrontier").requires(s -> s.hasPermission(2));
        root.then(Commands.literal("status").executes(c -> report(c.getSource(), true)));
        root.then(Commands.literal("disarm").executes(c -> report(c.getSource(), scene.reset())));
        var console = Commands.argument("console", BlockPosArgument.blockPos());
        for (int size : Scene.SIZES)
            console.then(Commands.literal(Integer.toString(size)).executes(c -> arm(c, size)));
        root.then(Commands.literal("arm").then(Commands.argument("origin", BlockPosArgument.blockPos())
                .then(Commands.argument("deployment", BlockPosArgument.blockPos()).then(console))));
        event.getDispatcher().register(root);
    }

    private int report(CommandSourceStack source, boolean ok) {
        String message = "Frontier "+(ok ? "OK " : "denied ")+scene.status();
        if (ok) source.sendSuccess(() -> Component.literal(message), false);
        else source.sendFailure(Component.literal(message));
        return ok ? 1 : 0;
    }

    private int arm(CommandContext<CommandSourceStack> c, int size) throws CommandSyntaxException {
        var source = c.getSource();
        var level = source.getLevel();
        var pos = BlockPosArgument.getBlockPos(c,"console").immutable();
        if (level != source.getServer().overworld() || !station(level, pos, false)) {
            source.sendFailure(Component.literal("Expected loaded Overworld GS-1 console above shaker"));
            return 0;
        }
        var order = new Scene.Order<>(BlockPosArgument.getBlockPos(c,"origin").immutable(),
                BlockPosArgument.getBlockPos(c,"deployment").immutable(), List.of(pos), size);
        return report(source, scene.arm(order));
    }

    private static boolean station(ServerLevel level, BlockPos pos, boolean working) {
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null) return false;
        var state = chunk.getBlockState(pos);
        return BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString().equals("tsugeology:gs_console")
                && BuiltInRegistries.BLOCK.getKey(chunk.getBlockState(pos.below()).getBlock()).toString().equals("tsugeology:gs_shaker")
                && chunk.getBlockEntities().containsKey(pos)
                && (!working || state.getOptionalValue(BlockStateProperties.LIT).orElse(false));
    }

    private void pulse(GroundPulse event) {
        var level = event.level();
        if (!level.getServer().isSameThread()) return;
        boolean overworld = level == level.getServer().overworld();
        var pos = event.source().above();
        if (!scene.matches(overworld, pos) || event.tick() != level.getGameTime() || !station(level, pos, true)) return;
        var order = scene.order();
        try {
            if (scene.pulse(overworld, pos, event.tick(), () -> {
                LOG.info("Frontier submit tick={} shaker={} target={} size={}",event.tick(),event.source(),pos,order.size());
                var result = Assault.start(level,order.origin(),order.deployment(),pos,order.size());
                return new Scene.Reply(result.accepted(),result.series(),result.message());
            })) LOG.info("Frontier pulse {}", scene.status());
        } catch (RuntimeException e) {
            LOG.error("Frontier: check waves status, no retry. "+scene.status(),e);
        }
    }
}
