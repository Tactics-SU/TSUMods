package su.tactics.research;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.server.level.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import su.tactics.engineering.api.*;
import su.tactics.research.Laboratory.Mechanical;

/** One durable record per laboratory. No chunk tickets, no mirrored lists in BEs. */
final class Links {
    record Node(String dimension,BlockPos pos,UUID serial) {
        static Node of(BlockEntity be) {
            UUID id=be instanceof Center c ? c.serial : ((Mechanical)be).serial;
            return new Node(be.getLevel().dimension().location().toString(),be.getBlockPos().immutable(),id);
        }
        BlockEntity resolve(ServerLevel level) {
            if(!dimension.equals(level.dimension().location().toString())) return null;
            var be=loaded(level,pos);
            return (be instanceof Center || be instanceof Mechanical) && equals(of(be)) ? be : null;
        }
        CompoundTag save() {
            var t=new CompoundTag();
            t.putString("dimension",dimension); t.putLong("position",pos.asLong()); t.putUUID("serial",serial);
            return t;
        }
        static Node read(CompoundTag t) {
            return new Node(t.getString("dimension"),BlockPos.of(t.getLong("position")),t.getUUID("serial"));
        }
    }
    record Link(Node center,Node lab,UUID team) {}
    private final Map<Node,Link> byLab=new LinkedHashMap<>();
    private final Progress data;
    Links(Progress data) { this.data=data; }
    Link get(Node lab) { return byLab.get(lab); }
    List<Link> members(Node center) {
        return byLab.values().stream().filter(l->l.center.equals(center)).toList();
    }
    boolean bind(Link link,int limit) {
        if(!link.center.dimension.equals(link.lab.dimension) || members(link.center).size()>=limit
            || byLab.putIfAbsent(link.lab,link)!=null) return false;
        data.setDirty(); return true;
    }
    void removed(BlockEntity be) {
        var node=Node.of(be);
        if(byLab.values().removeIf(l->l.lab.equals(node) || l.center.equals(node))) data.setDirty();
    }
    static BlockEntity loaded(ServerLevel level,BlockPos pos) {
        var chunk=level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
        return chunk!=null && level.shouldTickBlocksAt(pos) ? chunk.getBlockEntity(pos) : null;
    }
    static List<BlockPos> peers(Center c) {
        var net=Engineering.network(c);
        return switch(net.state()) {
            case ONLINE,PARTIAL -> net.peers();
            default -> List.of();
        };
    }
    static boolean authorized(ServerPlayer player,Center c,UUID team) {
        return team!=null && !player.isSpectator() && c.getLevel()==player.level() && !c.isRemoved()
            && player.canInteractWithBlock(c.getBlockPos(),4) && loaded(player.serverLevel(),c.getBlockPos())==c
            && team.equals(Ownership.player(player)) && team.equals(Ownership.machine(c,c.placer));
    }
    boolean change(ServerPlayer player,Center c,UUID team,Node lab,boolean attach) {
        if(!authorized(player,c,team)) return false;
        var center=Node.of(c);
        var old=get(lab);
        if(!attach) {
            if(old==null || !old.center.equals(center)) return false;
            byLab.remove(lab); data.setDirty(); return true;
        }
        var level=player.serverLevel();
        if(old!=null || !(lab.resolve(level) instanceof Mechanical m) || !team.equals(Ownership.machine(m,m.placer))
            || !peers(c).contains(lab.pos) || Laboratory.field(Engineering.modules(m))==null) return false;
        if(!bind(new Link(center,lab,team),c.capacity(level))) return false;
        // Pre-0.5.0 labs acquired their serial on load; persist even a completely idle lab.
        m.setChanged();
        c.setChanged();
        return true;
    }
    void save(CompoundTag root) {
        var list=new ListTag();
        for(var l:byLab.values()) {
            var t=new CompoundTag();
            t.put("center",l.center.save()); t.put("lab",l.lab.save()); t.putUUID("team",l.team); list.add(t);
        }
        if(!list.isEmpty()) root.put("links",list);
    }
    void load(CompoundTag root) {
        for(var entry:root.getList("links",Tag.TAG_COMPOUND)) {
            var t=(CompoundTag)entry;
            var l=new Link(Node.read(t.getCompound("center")),Node.read(t.getCompound("lab")),t.getUUID("team"));
            byLab.putIfAbsent(l.lab,l);
        }
    }
}
