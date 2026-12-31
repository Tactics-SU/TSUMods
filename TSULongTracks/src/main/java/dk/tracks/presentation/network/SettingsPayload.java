package dk.tracks.presentation.network;

import dk.tracks.application.GradeFormat;
import dk.tracks.domain.GradeSettings;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

public record SettingsPayload(GradeSettings settings) implements CustomPacketPayload {
    static final Type<SettingsPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath("tsulongtracks", "settings"));
    static final StreamCodec<RegistryFriendlyByteBuf, SettingsPayload> CODEC = StreamCodec.composite(
            ByteBufCodecs.INT, payload -> GradeFormat.pack(payload.settings),
            ByteBufCodecs.INT, payload -> payload.settings.maxDistance(),
            (packed, limit) -> new SettingsPayload(GradeFormat.unpack(packed, limit)));

    @Override
    public Type<SettingsPayload> type() {
        return TYPE;
    }
}
