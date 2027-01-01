package su.tactics.drones;

import java.util.*;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import su.tactics.drones.api.DroneOrders.Cell;

record Scene(ResourceLocation dimension,List<Cell> ghosts,List<Craft> drones) implements CustomPacketPayload {
    record Craft(int index,Vec3 pos,BlockState cargo) {}
    static final Type<Scene> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath(TSUDrones.ID,"scene"));
    static final StreamCodec<RegistryFriendlyByteBuf,Scene> CODEC=StreamCodec.ofMember(Scene::write,Scene::read);
    @Override public Type<Scene> type() { return TYPE; }

    private void write(RegistryFriendlyByteBuf b) {
        b.writeResourceLocation(dimension);
        b.writeCollection(ghosts,(buf,c)->{
            buf.writeBlockPos(c.pos());
            buf.writeVarInt(Block.getId(c.state()));
        });
        b.writeCollection(drones,(buf,d)->{
            buf.writeVarInt(d.index());
            buf.writeVec3(d.pos());
            buf.writeVarInt(d.cargo()==null ? 0 : Block.getId(d.cargo()));
        });
    }
    private static Scene read(RegistryFriendlyByteBuf b) {
        return new Scene(b.readResourceLocation(),
            b.readList(buf->new Cell(buf.readBlockPos(),Block.stateById(buf.readVarInt()))),
            b.readList(buf->{
                int id=buf.readVarInt();
                Vec3 pos=buf.readVec3();
                int state=buf.readVarInt();
                return new Craft(id,pos,state==0 ? null : Block.stateById(state));
            }));
    }
    // Client-only subscriber installs the sink. No references to client classes on dedicated servers.
    static java.util.function.Consumer<Scene> sink=s->{};
    static void receive(Scene scene) { sink.accept(scene); }
}
