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
    /** Server thread. An empty result means no survey, not zero capacity. */
    public static java.util.OptionalDouble capacity(ServerLevel level,int cx,int cz) {
        var land=PollutionAPI.land(level,cx,cz);
        return land.estimated()?java.util.OptionalDouble.empty():java.util.OptionalDouble.of(land.effective());
    }

    /** In a DemandEvent listener, retain only a successful request, never the event. */
    public record Request(ServerLevel level,int cx,int cz,ResourceLocation id,long step) {
        public static java.util.Optional<Request> submit(PollutionAPI.DemandEvent event,int cx,int cz,ResourceLocation id) {
            return event.request(cx,cz,id,4)?java.util.Optional.of(new Request(event.level(),cx,cz,id,event.step())):java.util.Optional.empty();
        }
        /** Read after transport on the same level. Credit once, then discard the request. */
        public java.util.Optional<PollutionAPI.Receipt> result() {
            return PollutionAPI.receipt(level,cx,cz,id).filter(r->r.step()==step);
        }
    }
    public static void main(String[] args) {
        assert PollutionAPI.burnDose(1,1600,1.5)==4;
        assert PollutionAPI.burnDose(2,800,1.5)==4;
        System.out.println("PASS external API consumer, no integrations");
    }
}
