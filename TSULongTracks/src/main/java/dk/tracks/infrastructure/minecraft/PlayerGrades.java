package dk.tracks.infrastructure.minecraft;

import com.simibubi.create.AllDataComponents;
import com.simibubi.create.content.trains.track.ITrackBlock;
import com.simibubi.create.content.trains.track.TrackBlockItem;
import dk.tracks.application.GradeFormat;
import dk.tracks.application.IGradePlayer;
import dk.tracks.domain.GradeSettings;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;

public record PlayerGrades(Player player) implements IGradePlayer {
    private static final String KEY = "LongTracksSettingsV3";
    private static final String LIMIT = "LongTracksMaxDistance";
    // Integrated client and server have distinct Player objects, even for the same UUID.
    private static final Set<Player> ENABLED =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));

    public static boolean rail(ItemStack stack) {
        return !stack.isEmpty()
                && (stack.getItem() instanceof TrackBlockItem
                        || stack.getItem() instanceof BlockItem item && item.getBlock() instanceof ITrackBlock);
    }

    @Override
    public boolean mainHandRail() {
        return rail(player.getMainHandItem());
    }

    @Override
    public boolean holding() {
        return !player.isSpectator() && (mainHandRail() || rail(player.getOffhandItem()));
    }

    @Override
    public boolean selecting() {
        return !player.isSpectator() && mainHandRail()
                && player.getMainHandItem().has(AllDataComponents.TRACK_CONNECTING_FROM);
    }

    @Override
    public boolean enabled() {
        return ENABLED.contains(player);
    }

    @Override
    public void setEnabled(boolean enabled) {
        if (enabled) {
            ENABLED.add(player);
        } else {
            ENABLED.remove(player);
        }
    }

    @Override
    public GradeSettings settings() {
        CompoundTag tag = player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG);
        return GradeFormat.unpack(tag.getInt(KEY), tag.getInt(LIMIT))
                .map(GradeSettings::modern)
                .orElseGet(TrackConfig::defaults);
    }

    @Override
    public void store(GradeSettings settings) {
        CompoundTag data = player.getPersistentData();
        CompoundTag tag = data.getCompound(Player.PERSISTED_NBT_TAG);
        tag.putInt(KEY, GradeFormat.pack(settings));
        tag.putInt(LIMIT, settings.maxDistance());
        data.put(Player.PERSISTED_NBT_TAG, tag);
    }
}
