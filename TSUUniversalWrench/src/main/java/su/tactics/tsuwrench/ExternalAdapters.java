package su.tactics.tsuwrench;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.fml.ModList;
import su.tactics.tsuwrench.api.v1.PickupAdapterV1;
import su.tactics.tsuwrench.api.v1.RegisterPickupAdaptersV1;

/** A set collected once from scoped common mod-bus events; never a first-wins registry. */
final class ExternalAdapters implements BlockAdapters.Adapter {
    private enum Kind { REJECTED, STATEFUL, PLAIN_DROP }
    private record Entry(String ownerVersion, Kind kind, PickupAdapterV1 adapter, ResourceLocation itemId) {}
    private record Registry(Map<ResourceLocation, Entry> entries, String fingerprint) {}
    private static volatile Registry registry;

    static void collect() {
        if (registry != null) throw new IllegalStateException("Wrench API v1 already initialized");
        var entries = new TreeMap<ResourceLocation, Entry>();
        ModList.get().forEachModInOrder(owner -> {
            var scope = new Registration(owner.getModId(), owner.getModInfo().getVersion().toString(), entries);
            try {
                owner.acceptEvent(new RegisterPickupAdaptersV1(scope::register, scope::registerPlainDrop));
            } finally {
                scope.close();
            }
        });
        try {
            var hash = MessageDigest.getInstance("SHA-256");
            entries.forEach((id, entry) -> {
                update(hash, id.toString());
                update(hash, entry.ownerVersion());
                // Keep the 0/1 encodings for original v1 entries; the new kind includes its item ID.
                hash.update((byte) switch (entry.kind()) { case REJECTED -> 0; case STATEFUL -> 1; case PLAIN_DROP -> 2; });
                if (entry.itemId() != null) update(hash, entry.itemId().toString());
            });
            registry = new Registry(Map.copyOf(entries), HexFormat.of().formatHex(hash.digest()));
            TsuWrench.LOG.info("Wrench API v1: {} target IDs, registry {}", entries.size(), registry.fingerprint());
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static void update(MessageDigest hash, String value) {
        hash.update(value.getBytes(StandardCharsets.UTF_8));
        hash.update((byte) 0);
    }

    static String fingerprint() { return Objects.requireNonNull(registry, "Wrench API v1 not initialized").fingerprint(); }

    private static final class Registration {
        private final String owner, version;
        private final Thread dispatchThread = Thread.currentThread();
        private Map<ResourceLocation, Entry> entries;

        Registration(String owner, String version, Map<ResourceLocation, Entry> entries) {
            this.owner = owner;
            this.version = version;
            this.entries = entries;
        }

        void close() { entries = null; }

        void register(ResourceLocation id, PickupAdapterV1 adapter) {
            if (ownsBlock(id)) put(id, new Entry(version, Kind.STATEFUL, Objects.requireNonNull(adapter), null));
        }

        void registerPlainDrop(ResourceLocation id, ResourceLocation itemId) {
            if (!ownsBlock(id)) return;
            Objects.requireNonNull(itemId);
            if (!owner.equals(itemId.getNamespace()) || !BuiltInRegistries.ITEM.containsKey(itemId)
                    || !itemId.equals(BuiltInRegistries.ITEM.getKey(BuiltInRegistries.ITEM.get(itemId)))) {
                TsuWrench.LOG.error("Wrench API v1 plain drop disabled for {}: {} is not a registered item in {}", id, itemId, owner);
                put(id, rejected());
            } else {
                put(id, new Entry(version, Kind.PLAIN_DROP, null, itemId));
            }
        }

        private boolean ownsBlock(ResourceLocation id) {
            if (Thread.currentThread() != dispatchThread || entries == null) {
                throw new IllegalStateException("Register during the Wrench API v1 event on the dispatch thread");
            }
            Objects.requireNonNull(id);
            if (owner.equals(id.getNamespace()) && !owner.equals("minecraft") && BuiltInRegistries.BLOCK.containsKey(id)
                    && id.equals(BuiltInRegistries.BLOCK.getKey(BuiltInRegistries.BLOCK.get(id)))) return true;
            TsuWrench.LOG.warn("Ignoring Wrench API v1 registration by {} for {}: not an exact registered block in the owner's namespace", owner, id);
            return false;
        }

        private Entry rejected() { return new Entry(version, Kind.REJECTED, null, null); }

        private void put(ResourceLocation id, Entry entry) {
            if (entries.putIfAbsent(id, entry) != null) {
                entries.put(id, rejected());
                TsuWrench.LOG.error("Duplicate Wrench API v1 registration: {} disabled", id);
            }
        }
    }

    @Override public boolean industrial() { return true; }
    @Override public boolean matches(Level level, BlockPos pos) { return entryAt(level, pos) != null; }

    private static Entry entryAt(Level level, BlockPos pos) {
        var snapshot = registry;
        return snapshot == null ? null : snapshot.entries().get(BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock()));
    }

    @Override public boolean dismantle(ServerPlayer player, BlockPos pos) {
        var level = player.serverLevel();
        var state = level.getBlockState(pos);
        var block = state.getBlock();
        var entry = entryAt(level, pos);
        if (entry == null || entry.kind() == Kind.REJECTED || state.isAir() || !state.getFluidState().isEmpty()
                || state.getDestroySpeed(level, pos) < 0 || !player.canInteractWithBlock(pos, 0.0)) return false;
        if (entry.kind() == Kind.PLAIN_DROP) {
            return PlainDrop.pack(player, level, pos, state, BuiltInRegistries.BLOCK.getKey(block), entry.itemId());
        }
        if (!(block.asItem() instanceof BlockItem item) || item.getBlock() != block
                || !BuiltInRegistries.BLOCK.getKey(block).equals(BuiltInRegistries.ITEM.getKey(item))) return false;
        var be = level.getBlockEntity(pos);
        if (state.hasBlockEntity() != (be != null) || (be != null && !be.getType().isValid(state))) return false;
        return BreakTransaction.packExternal(player, level, pos, state, be, () -> {
            var stack = entry.adapter().prepare(new PickupAdapterV1.Context(player, level, pos.immutable(), state, be));
            if (stack == null || !stack.is(item) || stack.getCount() != 1 || stack.has(DataComponents.BLOCK_ENTITY_DATA)
                    || stack.has(DataComponents.BLOCK_STATE)) return ItemStack.EMPTY;
            for (var change : stack.getComponentsPatch().entrySet()) {
                if (change.getKey() != DataComponents.CUSTOM_DATA || change.getValue().isEmpty()) return ItemStack.EMPTY;
            }
            return stack.copy();
        });
    }
}
