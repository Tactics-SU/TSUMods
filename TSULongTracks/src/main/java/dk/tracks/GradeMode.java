package dk.tracks;

import com.simibubi.create.AllDataComponents;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

/** Selection lasts for this player session. Integrated client and server use
 * separate player objects, so the preview cannot directly mutate server state. */
public record GradeMode(boolean smart) implements CustomPacketPayload {
    private static final Set<Player> ENABLED =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static final Type<GradeMode> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("tsulongtracks","grade"));
    private static final StreamCodec<RegistryFriendlyByteBuf, GradeMode> CODEC =
            StreamCodec.composite(ByteBufCodecs.BOOL,GradeMode::smart,GradeMode::new);

    public static boolean selecting(Player player) {
        var stack = player.getMainHandItem();
        return !player.isSpectator() && GradeSettings.rail(stack)
                && stack.has(AllDataComponents.TRACK_CONNECTING_FROM);
    }

    public static boolean enabled(Player player) { return ENABLED.contains(player); }

    public void apply(Player player) {
        if (smart) ENABLED.add(player);
        else ENABLED.remove(player);
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar=event.registrar("5");
        GradeSettings.register(registrar);
        registrar.playToServer(TYPE,CODEC,(mode,ctx) -> mode.apply(ctx.player()));
    }

    @Override public Type<GradeMode> type() { return TYPE; }
}
