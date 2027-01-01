package su.tactics.research;

import java.util.*;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;

// Definition order, button indices and graph coordinates live for exactly one menu.
final class TreeModel {
    record Pack(int item,int count) {}
    record Choice(ResourceLocation id,List<ResourceLocation> requires,int preparation,List<Pack> packs) {}
    record Part(ResourceLocation id,ResourceLocation field,boolean manual,Map<ResourceLocation,Integer> limits,
                int cycles,int experiment,int processing,List<Choice> options,int counter) {}
    record Node(ResourceLocation id,List<Integer> parents,List<Part> parts,int column,int row,int labLevel) {}
    final List<Node> nodes=new ArrayList<>();
    private final Map<ResourceLocation,Integer> indices=new HashMap<>();
    private final Map<Integer,Integer> rows=new HashMap<>();
    int counters;
    int columns, height;

    int index(ResourceLocation id) { return indices.getOrDefault(id,-1); }

    private void add(ResourceLocation id,List<Integer> parents,List<Part> parts,int labLevel) {
        int col=parents.stream().mapToInt(p->nodes.get(p).column()+1).max().orElse(0);
        int row=rows.merge(col,1,Integer::sum)-1;
        columns=Math.max(columns,col+1);
        height=Math.max(height,row+1);
        indices.put(id,nodes.size());
        nodes.add(new Node(id,parents,parts,col,row,labLevel));
    }

    static TreeModel build(Rules.Index rules,List<ResourceLocation> queue) {
        var tree=new TreeModel();
        var pending=new TreeSet<>(rules.techs().keySet());
        // Keep orphaned jobs removable after a datapack change.
        for(var id:queue) if(!pending.contains(id)) tree.add(id,List.of(),List.of(),0);
        while(!pending.isEmpty()) {
            int before=pending.size();
            // Add one tier at a time, keeping siblings near their parents.
            var ready=pending.stream().filter(id->tree.indices.keySet().containsAll(rules.techs().get(id).requires()))
                .sorted(Comparator.comparingDouble(id->rules.techs().get(id).requires().stream()
                    .mapToInt(p->tree.nodes.get(tree.index(p)).row()).average().orElse(0))).toList();
            for(var id:ready) {
                var tech=rules.techs().get(id);
                var parts=new ArrayList<Part>();
                for(var p:tech.parts()) {
                    var c=p.cost();
                    var choices=new ArrayList<Choice>();
                    for(var o:c.options()) {
                        var packs=o.packs().entrySet().stream().map(e->new Pack(Item.getId(e.getKey()),e.getValue()))
                            .sorted(Comparator.comparingInt(Pack::item)).toList();
                        choices.add(new Choice(o.id(),o.requires(),o.preparation(),packs));
                    }
                    parts.add(new Part(p.id(),p.field(),p.manual(),p.limits(),c.cycles(),c.experiment(),
                        c.processing(),List.copyOf(choices),tree.counters++));
                }
                tree.add(id,tech.requires().stream().map(tree::index).toList(),parts,tech.labLevel());
                pending.remove(id);
            }
            if(before==pending.size()) throw new IllegalArgumentException("Invalid graph");
        }
        return tree;
    }

    void write(FriendlyByteBuf b) {
        b.writeVarInt(nodes.size());
        for(var n:nodes) {
            b.writeResourceLocation(n.id());
            b.writeVarInt(n.labLevel());
            b.writeCollection(n.parents(), FriendlyByteBuf::writeVarInt);
            b.writeVarInt(n.parts().size());
            for(var p:n.parts()) {
                b.writeResourceLocation(p.id());
                b.writeResourceLocation(p.field());
                b.writeBoolean(p.manual());
                b.writeMap(p.limits(),FriendlyByteBuf::writeResourceLocation,FriendlyByteBuf::writeVarInt);
                b.writeVarInt(p.cycles());
                b.writeVarInt(p.experiment());
                b.writeVarInt(p.processing());
                b.writeCollection(p.options(),(buf,o)->{
                    buf.writeResourceLocation(o.id());
                    buf.writeCollection(o.requires(),FriendlyByteBuf::writeResourceLocation);
                    buf.writeVarInt(o.preparation());
                    buf.writeCollection(o.packs(),(out,pack)->{
                        out.writeVarInt(pack.item());
                        out.writeVarInt(pack.count());
                    });
                });
            }
        }
    }

    static TreeModel read(FriendlyByteBuf b) {
        var tree=new TreeModel();
        for(int i=b.readVarInt();i>0;i--) {
            var id=b.readResourceLocation();
            int labLevel=b.readVarInt();
            var parents=b.readList(FriendlyByteBuf::readVarInt);
            var parts=new ArrayList<Part>();
            for(int j=b.readVarInt();j>0;j--)
                parts.add(new Part(b.readResourceLocation(),b.readResourceLocation(),b.readBoolean(),
                    b.readMap(FriendlyByteBuf::readResourceLocation,FriendlyByteBuf::readVarInt),
                    b.readVarInt(),b.readVarInt(),b.readVarInt(),b.readList(buf->new Choice(
                        buf.readResourceLocation(),buf.readList(FriendlyByteBuf::readResourceLocation),buf.readVarInt(),
                        buf.readList(in->new Pack(in.readVarInt(),in.readVarInt())))),tree.counters++));
            tree.add(id,parents,parts,labLevel);
        }
        return tree;
    }

    boolean change(Progress progress,UUID owner,int action) {
        if(owner==null || action<1 || action>2*nodes.size()) return false;
        var id=nodes.get((action-1)/2).id();
        return action%2==1 ? progress.enqueue(owner,id) : progress.remove(owner,id);
    }
}
