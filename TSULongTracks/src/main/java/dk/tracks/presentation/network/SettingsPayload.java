package dk.tracks.presentation.network;

import dk.tracks.application.GradeFormat;
import dk.tracks.domain.GradeSettings;
import java.util.Optional;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

public record SettingsPayload(int packed, int limit) implements CustomPacketPayload {
    static final Type<SettingsPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath("tsulongtracks", "settings"));
    static final StreamCodec<RegistryFriendlyByteBuf, SettingsPayload> CODEC = StreamCodec.composite(
            ByteBufCodecs.INT, SettingsPayload::packed,
            ByteBufCodecs.INT, SettingsPayload::limit,
            SettingsPayload::new);

    public SettingsPayload(GradeSettings settings) {
        this(GradeFormat.pack(settings), settings.maxDistance());
    }

    public Optional<GradeSettings> settings() {
        return GradeFormat.unpack(packed, limit);
    }

    @Override
    public Type<SettingsPayload> type() {
        return TYPE;
    }
}
