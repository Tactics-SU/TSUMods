package tsu.geology.test;

import net.minecraft.commands.Commands;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import java.util.concurrent.atomic.AtomicInteger;
import static com.mojang.brigadier.arguments.IntegerArgumentType.*;

/** Dedicated QA only. No chunk requests. Compare with saved terrain outside the game. */
@Mod("anchorprobe")
public final class AnchorProbe {
    private final AtomicInteger loads = new AtomicInteger();
    public AnchorProbe() {
        NeoForge.EVENT_BUS.addListener((ChunkEvent.Load event) -> loads.incrementAndGet());
        NeoForge.EVENT_BUS.addListener((RegisterCommandsEvent e) -> {
            for (String pass : new String[]{"before", "after"})
                e.getDispatcher().register(Commands.literal("anchor" + pass).requires(s -> s.hasPermission(4))
                    .then(Commands.argument("x", integer(-1800000,1800000))
                    .then(Commands.argument("z", integer(-1800000,1800000))
                    .executes(c -> sample(c.getSource().getServer().overworld(), pass,
                        getInteger(c,"x"),getInteger(c,"z"))))));
        });
    }
    private int sample(ServerLevel level, String pass, int cx, int cz) {
        var source = level.getChunkSource();
        if (!(source.getGenerator() instanceof NoiseBasedChunkGenerator noise))
            throw new IllegalStateException("Expected noise generator");
        var random = source.randomState();
        var data = new CompoundTag();
        int[] heights = new int[32*32], times = new int[heights.length];
        int before = loads.get(), count = source.getLoadedChunksCount();
        for (int j=0;j<heights.length;j++) {
            int i = pass.equals("after") ? heights.length-1-j : j;
            int x = cx*16+4*(i%32)+2, z = cz*16+4*(i/32)+2;
            long start = System.nanoTime();
            heights[i] = noise.getBaseHeight(x,z,Heightmap.Types.OCEAN_FLOOR_WG,level,random)-1;
            times[j] = Math.toIntExact(System.nanoTime()-start);
        }
        data.putInt("events",loads.get()-before);
        data.putInt("delta",source.getLoadedChunksCount()-count);
        data.putIntArray("y",heights);
        data.putIntArray("ns",times);
        level.getServer().getCommandStorage().set(ResourceLocation.fromNamespaceAndPath(
            "anchorprobe",pass+"_"+cx+"_"+cz),data);
        return 1;
    }
}
