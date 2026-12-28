package su.tactics.tsubiters.breach;

import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.fml.ModLoadingContext;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.attachment.IAttachmentHolder;
import net.neoforged.neoforge.attachment.IAttachmentSerializer;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.registries.NeoForgeRegistries;
import net.neoforged.neoforge.registries.RegisterEvent;

/** Internal mixin bridge and sparse chunk attachment. Public callbacks are invoked from transformed classes. */
public final class StructureTracking {
    static final int MAX_MARKS = 16_384;
    static final IAttachmentSerializer<ListTag, Marks> SERIALIZER = new Serializer();
    private static final AttachmentType<Marks> MARKS = AttachmentType.builder(Marks::new).serialize(SERIALIZER).build();
    private static final ResourceLocation KEY = ResourceLocation.fromNamespaceAndPath("tsubiters", "placed_structures");
    private static volatile boolean registered;

    private StructureTracking() {}

    /** Presence guarantees the chunk-write hook is installed; never trust provenance without it. */
    public interface ChunkHook {}

    static void register() {
        var bus = ModLoadingContext.get().getActiveContainer().getEventBus();
        bus.addListener((RegisterEvent event) -> event.register(NeoForgeRegistries.Keys.ATTACHMENT_TYPES, registry -> {
            registry.register(KEY, MARKS);
            registered = true;
        }));
    }

    /** Called only in the accepted, single-snapshot branch of CommonHooks. */
    public static void placed(ServerLevel level, ServerPlayer player, Item item, BlockSnapshot snapshot) {
        if (player instanceof FakePlayer || !(item instanceof BlockItem blockItem)
                || !snapshot.getState().canBeReplaced() || snapshot.getTag() != null) return;
        BlockPos pos = snapshot.getPos();
        LevelChunk chunk = Structures.loadedChunk(level, pos);
        if (!registered || !(chunk instanceof ChunkHook)) return;
        BlockState live = chunk.getBlockState(pos);
        if (live == snapshot.getState() || live.getBlock() != blockItem.getBlock() || !Structures.safe(chunk, pos, live)) return;
        if (chunk.getData(MARKS).add(key(pos), live)) chunk.setUnsaved(true);
    }

    /** Invalidate before the palette write, including writes that later return null or are rolled back. */
    public static void beforeWrite(LevelChunk chunk, BlockPos pos, BlockState next) {
        if (!registered || !chunk.hasAttachments() || !(chunk.getLevel() instanceof ServerLevel level)
                || !level.getServer().isSameThread()) return;
        Marks marks = chunk.getExistingDataOrNull(MARKS);
        if (marks == null) return;
        int key = key(pos);
        BlockState saved = marks.state(key);
        if (saved != null && (saved != next || saved != chunk.getBlockState(pos))) forget(chunk, marks, key);
    }

    static boolean recorded(LevelChunk chunk, BlockPos pos, BlockState live) {
        if (!registered || !(chunk instanceof ChunkHook) || !chunk.hasAttachments()) return false;
        Marks marks = chunk.getExistingDataOrNull(MARKS);
        if (marks == null) return false;
        int key = key(pos);
        BlockState saved = marks.state(key);
        if (saved == live) return true;
        if (saved != null) forget(chunk, marks, key);
        return false;
    }

    private static void forget(LevelChunk chunk, Marks marks, int key) {
        marks.remove(key);
        if (marks.isEmpty()) chunk.removeData(MARKS);
        else chunk.setUnsaved(true);
    }

    static int key(BlockPos pos) {
        return (pos.getY() << 8) | ((pos.getZ() & 15) << 4) | (pos.getX() & 15);
    }

    static final class Marks {
        private final Int2ObjectOpenHashMap<BlockState> states = new Int2ObjectOpenHashMap<>(4);

        boolean add(int key, BlockState state) {
            if (states.size() >= MAX_MARKS || states.containsKey(key)) return false;
            states.put(key, state);
            return true;
        }

        BlockState state(int key) { return states.get(key); }
        void remove(int key) { states.remove(key); }
        boolean isEmpty() { return states.isEmpty(); }
    }

    private static final class Serializer implements IAttachmentSerializer<ListTag, Marks> {
        @Override
        public Marks read(IAttachmentHolder holder, ListTag tag, HolderLookup.Provider provider) {
            var marks = new Marks();
            if (tag.size() > MAX_MARKS) return marks;
            var blocks = provider.lookupOrThrow(Registries.BLOCK);
            for (var value : tag) {
                if (!(value instanceof CompoundTag row) || !row.contains("p", Tag.TAG_INT)
                        || !row.contains("s", Tag.TAG_COMPOUND)) continue;
                int key = row.getInt("p");
                int y = key >> 8;
                if (y < -2048 || y >= 2048) continue;
                if (holder instanceof LevelChunk chunk && chunk.isOutsideBuildHeight(y)) continue;
                CompoundTag data = row.getCompound("s");
                BlockState state = NbtUtils.readBlockState(blocks, data);
                if (!Structures.simple(state.getBlock()) || !NbtUtils.writeBlockState(state).equals(data)) continue;
                if (!marks.add(key, state)) return new Marks();
            }
            return marks;
        }

        @Override
        public ListTag write(Marks marks, HolderLookup.Provider provider) {
            if (marks.isEmpty()) return null;
            var tag = new ListTag();
            for (var entry : marks.states.int2ObjectEntrySet()) {
                var row = new CompoundTag();
                row.putInt("p", entry.getIntKey());
                row.put("s", NbtUtils.writeBlockState(entry.getValue()));
                tag.add(row);
            }
            return tag;
        }
    }
}
