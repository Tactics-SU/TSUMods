package dk.tracks;

import com.simibubi.create.AllDataComponents;
import com.simibubi.create.content.trains.track.TrackBlock;
import com.simibubi.create.content.trains.track.TrackBlockEntity;
import com.simibubi.create.content.trains.track.TrackPlacement;
import com.simibubi.create.content.trains.track.TrackShape;
import dk.tracks.domain.GradeSettings;
import dk.tracks.infrastructure.minecraft.PlayerGrades;
import dk.tracks.infrastructure.minecraft.TrackConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("tsulongtracks")
@PrefixGameTestTemplate(false)
public final class ConfigTests {
    @GameTest(template = "empty")
    public static void serverLimit(GameTestHelper h) throws Exception {
        var level = h.getLevel();
        var player = h.makeMockPlayer(GameType.CREATIVE);
        var grades = new PlayerGrades(player);
        h.assertTrue(TrackConfig.debugLogging(), "debug logging");
        h.assertTrue(TrackConfig.scanBudget() == 128, "graph budget");
        h.assertTrue(TrackConfig.refreshTicks() == 7, "ticket interval");
        h.assertTrue(grades.settings().equals(new GradeSettings(64, 4, 96)), "configured defaults");
        var track = (TrackBlock) BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:track"));
        var state = track.defaultBlockState().setValue(TrackBlock.SHAPE, TrackShape.XO);
        var start = h.absolutePos(new BlockPos(0, 2, 0));
        level.setBlockAndUpdate(start, state);
        var item = new ItemStack(track);
        var east = new Vec3(1, 0, 0);
        item.set(AllDataComponents.TRACK_CONNECTING_FROM, new TrackPlacement.ConnectingFrom(
                start, east, new Vec3(0, 1, 0), track.getCurveStart(level, start, state, east)));
        player.setItemInHand(InteractionHand.MAIN_HAND, item);
        grades.request(GradeSettings.DEFAULT);
        h.assertTrue(grades.settings().maxDistance() == 0, "personal override");
        var message = TrackPlacement.PlacementInfo.class.getDeclaredField("message");
        message.setAccessible(true);
        for (boolean extended : new boolean[] {false, true}) {
            var result = TrackPlacement.tryConnect(level, player, start.east(33), state, item, false, extended);
            h.assertTrue(String.valueOf(message.get(result)).contains("too_far"), "server limit bypassed");
        }
        h.assertTrue(!(level.getBlockEntity(start) instanceof TrackBlockEntity), "unexpected connection");
        h.succeed();
    }
}
