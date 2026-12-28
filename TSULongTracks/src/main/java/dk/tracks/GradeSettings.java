package dk.tracks;

import com.simibubi.create.content.trains.track.ITrackBlock;
import com.simibubi.create.content.trains.track.TrackBlockItem;
import com.simibubi.create.content.trains.track.TrackPlacement;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/** The placement limit is personal. minBend and factor are retained for saved V3 curves. */
@EventBusSubscriber(modid="tsulongtracks")
public record GradeSettings(int radius, int minBend, int factor, int preferred, int maxDistance) implements CustomPacketPayload {
    public static final int FIVE_IN_32 = 65;
    public GradeSettings(int radius,int preferred,int maxDistance) {
        this(radius,2,150,preferred,maxDistance);
    }
    public GradeSettings modern() { return new GradeSettings(radius,preferred,maxDistance); }
    public GradeSettings(int radius,int minBend,int factor,int preferred) {
        this(radius,minBend,factor,preferred,0);
    }
    public GradeSettings geometry() {
        return maxDistance==0?this:new GradeSettings(radius,minBend,factor,preferred);
    }
    public static double horizontalSquared(net.minecraft.core.Vec3i a,net.minecraft.core.Vec3i b) {
        double dx=(double)a.getX()-b.getX(), dz=(double)a.getZ()-b.getZ();
        return dx*dx+dz*dz;
    }
    public boolean permits(net.minecraft.core.BlockPos a,net.minecraft.core.Vec3i b) {
        // Global safety envelope in XYZ, personal building standard in XZ.
        return a.distSqr(b)<=2*256*256 &&
                (maxDistance==0 || horizontalSquared(a,b)<=maxDistance*maxDistance);
    }
    public static final GradeSettings DEFAULT = new GradeSettings(48,FIVE_IN_32,0);
    static final GradeSettings V2 = new GradeSettings(20,2,200,0);
    private static final String KEY = "LongTracksSettingsV3";
    private static final Type<GradeSettings> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("tsulongtracks","settings"));
    private static final StreamCodec<RegistryFriendlyByteBuf,GradeSettings> CODEC =
            StreamCodec.composite(ByteBufCodecs.INT,GradeSettings::pack,ByteBufCodecs.INT,GradeSettings::maxDistance,GradeSettings::unpack);

    public boolean valid() {
        return radius>=8 && radius<=128 && minBend>=2 && minBend<=16
                && factor>=150 && factor<=300 && (preferred==0 || preferred>=3 && preferred<=FIVE_IN_32)
                && maxDistance>=0 && maxDistance<=362;
    }

    // One byte per field. Store the target factor relative to the curvature floor.
    public int pack() { return radius | (minBend<<8) | ((factor-150)<<16) | (preferred<<24); }
    public static GradeSettings unpack(int bits) { return unpack(bits,0); }
    private static GradeSettings unpack(int bits,int limit) {
        return new GradeSettings(bits&255,(bits>>>8)&255,150+((bits>>>16)&255),bits>>>24,limit);
    }

    public static boolean rail(ItemStack stack) {
        return !stack.isEmpty() && (stack.getItem() instanceof TrackBlockItem
                || stack.getItem() instanceof BlockItem item && item.getBlock() instanceof ITrackBlock);
    }

    public static boolean holding(Player p) {
        return p!=null && !p.isSpectator() && (rail(p.getMainHandItem()) || rail(p.getOffhandItem()));
    }

    public static GradeSettings get(Player player) {
        var tag=player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG);
        var settings=unpack(tag.getInt(KEY),tag.getInt("LongTracksMaxDistance"));
        return settings.valid()?settings.modern():DEFAULT;
    }

    private void store(Player player) {
        var data=player.getPersistentData();
        var tag=data.getCompound(Player.PERSISTED_NBT_TAG);
        tag.putInt(KEY,pack());
        tag.putInt("LongTracksMaxDistance",maxDistance);
        data.put(Player.PERSISTED_NBT_TAG,tag);
    }

    public void request(Player player) {
        if(valid() && holding(player))modern().store(player);
    }

    private static void sync(Player p) {
        if(p instanceof ServerPlayer server) PacketDistributor.sendToPlayer(server,get(server));
    }

    @SubscribeEvent public static void join(PlayerEvent.PlayerLoggedInEvent e) { sync(e.getEntity()); }
    @SubscribeEvent public static void respawn(PlayerEvent.PlayerRespawnEvent e) { sync(e.getEntity()); }
    @SubscribeEvent public static void dimension(PlayerEvent.PlayerChangedDimensionEvent e) { sync(e.getEntity()); }

    static void register(PayloadRegistrar registrar) {
        registrar.playBidirectional(TYPE,CODEC,(value,ctx)->{
            var p=ctx.player();
            if(p instanceof ServerPlayer){
                value.request(p);
                sync(p);
            } else if(value.valid()){
                value.store(p);
                TrackPlacement.cached=null;
            }
        });
    }

    @Override public Type<GradeSettings> type() { return TYPE; }
}
