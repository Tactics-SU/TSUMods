package su.tactics.engineering;

import java.util.*;
import net.minecraft.core.*;
import net.minecraft.nbt.*;
import net.minecraft.server.level.*;
import net.minecraft.world.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.*;

import net.minecraft.world.level.saveddata.SavedData;

final class Wires extends SavedData {
    private final Map<BlockPos,Map<BlockPos,Integer>> index=new HashMap<>();
    static Wires of(ServerLevel l){
        return l.getDataStorage().computeIfAbsent(new Factory<>(Wires::new,Wires::read,null),"tsuengineering_lines");
    }
    Set<BlockPos> neighbors(BlockPos p){return index.getOrDefault(p,Map.of()).keySet();}
    private void add(BlockPos a,BlockPos b,int paid){
        index.computeIfAbsent(a,k->new HashMap<>()).put(b,paid);
        index.computeIfAbsent(b,k->new HashMap<>()).put(a,paid);
        setDirty();
    }
    public CompoundTag save(CompoundTag tag,HolderLookup.Provider access){
        var rows=new ListTag();
        index.forEach((a,map)->map.forEach((b,n)->{
            if(a.compareTo(b)>=0)return;
            var row=new CompoundTag();
            row.putLong("a",a.asLong());row.putLong("b",b.asLong());row.putInt("paid",n);
            rows.add(row);
        }));
        tag.put("lines",rows);
        return tag;
    }
    static Wires read(CompoundTag tag,HolderLookup.Provider access){
        var data=new Wires();
        for(var t:tag.getList("lines",Tag.TAG_COMPOUND)){
            var row=(CompoundTag)t;
            var a=BlockPos.of(row.getLong("a"));
            var b=BlockPos.of(row.getLong("b"));
            int paid=row.getInt("paid");
            if(a.compareTo(b)<0 && paid>=0 && paid<=64)data.add(a,b,paid);
        }
        return data;
    }
    static void sync(ServerLevel l,BlockPos p){
        var s=Span.socket(l,p);
        if(s!=null)s.refresh(l);
    }
    record Action(boolean success,net.minecraft.network.chat.Component message){}
    private Action reject(String key,Object... args){return new Action(false,Reel.message(key,args));}
    Action use(ServerLevel l,ServerPlayer player,InteractionHand hand,ItemStack stack,Socket a,Socket b,boolean cut){
        var span=Span.between(a,b);
        if(a==null||b==null)return reject("lost");
        if(span==null)return reject("range");
        for(var p:span.corridor())if(!Span.loaded(l,p)||!Reel.allowed(l,p,player,hand))return reject("denied");
        var first=a.getBlockPos();
        var last=b.getBlockPos();
        if(cut)return detach(l,first,last,true)?new Action(true,Reel.message("removed")):reject("absent");
        if(neighbors(first).contains(last))return reject("duplicate");
        if(neighbors(first).size()>=a.capacity()||neighbors(last).size()>=b.capacity())return reject("full");
        var at=span.obstruction(l,false);
        if(at!=null)return reject("obstacle",at.toShortString());
        int paid=player.getAbilities().instabuild?0:span.cost();
        if(stack.getCount()<paid)return reject("need",paid);
        add(first,last,paid);
        stack.shrink(paid);
        sync(l,first);sync(l,last);
        return new Action(true,Reel.message("mounted",span.cost()));
    }
    private boolean detach(ServerLevel l,BlockPos a,BlockPos b,boolean keepFirst){
        if(!neighbors(a).contains(b))return false;
        int paid=index.get(a).remove(b);
        index.get(b).remove(a);
        if(neighbors(a).isEmpty())index.remove(a);
        if(neighbors(b).isEmpty())index.remove(b);
        setDirty();
        sync(l,b);
        if(keepFirst)sync(l,a);
        if(paid>0)Block.popResource(l,a,new ItemStack(Parts.CABLE.get(),paid));
        return true;
    }
    record Route(Set<BlockPos> nodes, boolean incomplete, boolean limit) {}
    // Only the explicit diagnostic pays for checking non-tree edges of rings.
    private static final class Survey {
        final Set<BlockPos> visited=new HashSet<>();
        final List<net.minecraft.network.chat.Component> faults=new ArrayList<>();
        int meters;
        void problem(String key,BlockPos from,BlockPos to,BlockPos at){
            faults.add(Reel.message(key,from.toShortString(),to.toShortString(),at.toShortString()));
        }
    }
    void diagnose(ServerLevel l,BlockPos p,int capacity,net.minecraft.world.entity.player.Player player){
        var survey=new Survey();
        var route=trace(l,p,survey);
        boolean partial=route.limit()||!survey.faults.isEmpty();
        player.displayClientMessage(Reel.message("summary",neighbors(p).size(),capacity,route.nodes().size(),
            survey.meters,Reel.message(route.limit()?"limit":partial?"partial":"complete")),true);
        if(partial){
            player.displayClientMessage(Reel.message("faults",survey.faults.size()),false);
            survey.faults.stream().limit(5).forEach(line->player.displayClientMessage(line,false));
        }
    }
    Route trace(ServerLevel l,BlockPos start){return trace(l,start,null);}
    private Route trace(ServerLevel l,BlockPos start,Survey survey){
        var seen=new LinkedHashSet<BlockPos>();
        var queue=new ArrayDeque<BlockPos>();
        seen.add(start);queue.add(start);
        boolean incomplete=false;
        while(!queue.isEmpty()){
            var p=queue.remove();
            if(survey!=null)survey.visited.add(p);
            for(var q:neighbors(p)){
                if(survey==null?seen.contains(q):survey.visited.contains(q))continue;
                if(!seen.contains(q)&&seen.size()>=256)return new Route(seen,true,true);
                var span=Span.between(Span.socket(l,p),Span.socket(l,q));
                if(span==null){
                    incomplete=true;
                    if(survey!=null)survey.problem(Span.loaded(l,q)?"missing":"unavailable",p,q,q);
                    continue;
                }
                if(survey!=null)survey.meters+=span.cost();
                var at=span.obstruction(l,true);
                if(at!=null){
                    incomplete=true;
                    if(survey!=null)survey.problem(!Span.loaded(l,at)||!l.shouldTickBlocksAt(at)?"unavailable":"blocked",p,q,at);
                    continue;
                }
                if(seen.add(q))queue.add(q);
            }
        }
        return new Route(seen,incomplete,false);
    }

    void removeAll(ServerLevel l,BlockPos p){
        for(var q:List.copyOf(neighbors(p)))detach(l,p,q,false);
    }
}
