package dk.tracks.presentation.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

public record GradeMode(boolean smart) implements CustomPacketPayload {
    static final Type<GradeMode> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath("tsulongtracks", "grade"));
    static final StreamCodec<RegistryFriendlyByteBuf, GradeMode> CODEC =
            StreamCodec.composite(ByteBufCodecs.BOOL, GradeMode::smart, GradeMode::new);

    @Override
    public Type<GradeMode> type() {
        return TYPE;
    }
}
