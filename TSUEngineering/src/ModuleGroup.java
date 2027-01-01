package su.tactics.engineering;

import java.util.*;
import java.util.function.Function;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import su.tactics.engineering.api.ModuleSnapshot;
import su.tactics.multiblocks.api.*;
import su.tactics.multiblocks.api.Blueprint.*;
import su.tactics.multiblocks.api.Features.*;
import su.tactics.multiblocks.api.Multiblocks.Entry;
import static su.tactics.engineering.api.ModuleSnapshot.State.*;

/** Interior adapter for the fixed 4-cube only. The shell still comes from FixedPattern. */
final class ModuleGroup {
    private final Map<String,Block> types=new LinkedHashMap<>();
    private final Set<String> keys=new LinkedHashSet<>();

    ModuleGroup(Block example,List<Block> allowed) {
        if(example==null || allowed.isEmpty() || allowed.getFirst()!=example)
            throw new IllegalArgumentException("Expected a volume with its example block first");
        for(var block:List.copyOf(allowed)){
            var id=BuiltInRegistries.BLOCK.getKey(block);
            if(block.defaultBlockState().isAir() || block.asItem()==Items.AIR ||
                    BuiltInRegistries.BLOCK.get(id)!=block || types.containsValue(block))
                throw new IllegalArgumentException("Invalid or duplicate module "+id);
            types.put("module:"+id,block);
        }
    }

    Blueprint register(Blueprint base,Block controller,Function<Blueprint,Entry> factory,Profile profile){
        var slots=new ArrayList<Cell>();
        var driveKeys=new LinkedHashSet<String>();
        var air=Option.air("empty");
        var options=types.entrySet().stream().map(e->Option.block(e.getKey(),e.getValue())).toList();
        for(var cell:base.cells()){
            var shaft=cell.option("drive");
            if(shaft!=null){
                // Derive the exterior normal from the very same shaft model (including LEGACY).
                driveKeys.add(cell.key());
                var choices=new ArrayList<>(cell.choices());
                var facing=net.minecraft.world.level.block.state.properties.BlockStateProperties.FACING;
                choices.add(new Option("electric",
                    f->Parts.ELECTRIC.get().defaultBlockState().setValue(facing,Drive.direction(shaft.model().apply(f))),
                    (s,f)->s.is(Parts.ELECTRIC.get()) && s.getValue(facing)==Drive.direction(shaft.model().apply(f))));
                slots.add(new Cell(cell.key(),cell.at(),Kind.PART,choices));
                continue;
            }
            boolean sample=cell.option("module")!=null;
            if(!sample && cell.kind()!=Kind.AIR){slots.add(cell);continue;}
            keys.add(cell.key());
            var choices=new ArrayList<>(options);
            if(sample)choices.add(air); else choices.addFirst(air);
            slots.add(new Cell(cell.key(),cell.at(),Kind.PART,choices));
        }
        if(keys.size()!=8)throw new IllegalArgumentException("Expected eight interior cells");
        var limits=base.limits().stream().filter(l->!l.role().equals("drive")).toList();
        var plan=new Blueprint(base.id(),base.origin(),slots,limits);
        var rules=new ArrayList<>(profile.rules());
        rules.add(Rule.count("machine.tsuengineering.one_drive",driveKeys,Set.of("drive","electric"),1,1));
        rules.add(Rule.count("modules.tsuengineering.missing",keys,types.keySet(),1,8));
        rules.add(Rule.exclusive("modules.tsuengineering.mixed",keys,types.keySet()));
        var entry=factory.apply(plan);
        if(entry.plan()!=plan || entry.anchor()!=controller)throw new IllegalArgumentException("Mismatched entry");
        var complete=new Profile(profile.name(),rules,profile.ports(),profile.selected(),profile.status());
        Features.register(entry,complete);
        if(!Features.of(plan).rules().containsAll(rules))throw new IllegalStateException("Missing module rules");
        return plan;
    }

    // Consume the same inspection as the shaft/ports, never rescan blocks. A RULE issue has
    // no position; matched role lists still provide the real conflicting world coordinates.
    ModuleSnapshot read(Inspection.Result result){
        for(var issue:result.issues()){
            if(issue.key()!=null && keys.contains(issue.key()) &&
                    (issue.error()==Inspection.Error.WRONG_PART || issue.error()==Inspection.Error.OBSTRUCTED))
                return new ModuleSnapshot(OBSTRUCTED,null,0,issue.pos());
        }
        Block type=null;
        BlockPos first=null, conflict=null;
        int n=0;
        for(var e:types.entrySet()){
            var positions=result.positions(e.getKey());
            if(positions.isEmpty())continue;
            var p=Collections.min(positions);
            if(first==null || first.compareTo(p)>0){
                conflict=first;
                first=p;
                type=e.getValue();
            }else if(conflict==null || conflict.compareTo(p)>0)conflict=p;
            n+=positions.size();
        }
        if(conflict!=null)return new ModuleSnapshot(MIXED,null,0,conflict);
        if(n==0)return new ModuleSnapshot(MISSING,null,0,null);
        return new ModuleSnapshot(READY,type,n,null);
    }
}
