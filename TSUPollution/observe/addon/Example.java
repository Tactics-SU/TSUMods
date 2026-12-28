package example;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import su.tactics.tsupollution.api.PollutionAPI;

/** An addon calls this only after a successful private burner commit. */
public final class Example {
    public static boolean burned(ServerLevel level,BlockPos pos,long units) {
        return PollutionAPI.burn(level,pos,ResourceLocation.parse("example:burner"),PollutionAPI.Kind.GAS,
                ResourceLocation.parse("example:gas"),units,0,tag->tag.equals(ResourceLocation.parse("example:gases")));
    }
    public static void main(String[] args) {
        assert PollutionAPI.burnDose(1,1600,1.5)==4;
        assert PollutionAPI.burnDose(2,800,1.5)==4;
        System.out.println("PASS external API consumer, no integrations");
    }
}
