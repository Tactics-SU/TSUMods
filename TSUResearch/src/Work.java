package su.tactics.research;

import java.util.*;
import java.util.function.IntUnaryOperator;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;

public final class Work {
    private Work() {}
    private static int slots(Container input) {
        return input instanceof Inventory ? Inventory.INVENTORY_SIZE : input.getContainerSize();
    }
    private static boolean usable(Container input,ItemStack stack,Item item) {
        return stack.is(item) && (!(input instanceof Inventory) || stack.getComponentsPatch().isEmpty());
    }
    static int available(Container input,Item item) {
        if(input==null) return 0;
        if(!(input instanceof Inventory)) return input.countItem(item);
        int n=0;
        for(int i=0;i<slots(input);i++) {
            var stack=input.getItem(i);
            if(usable(input,stack,item)) n+=stack.getCount();
        }
        return n;
    }

    record Job(ResourceLocation id, Rules.Part part, int paid) {
    }
    record Step(Rules.Option option,int stage,long credit,boolean locked) {
        int work(Job job) { return job.part.cost().work(stage,option); }
        boolean ready(Progress progress,UUID owner,Container input) {
            return option.open(progress,owner) && supplied(option,input);
        }
    }

    private static boolean supplied(Rules.Option option,Container input) {
        for(var e:option.packs().entrySet()) if(available(input,e.getKey())<e.getValue()) return false;
        return true;
    }

    // Also used for the monitor. An unready preview is never persisted.
    static Step preview(Progress progress,CompoundTag timer,UUID owner,Job job,Container input) {
        var c=job.part.cost();
        var pick=c.options().getFirst();
        if(same(timer,owner,job)) {
            int stage=timer.getInt("stage");
            if(!c.staged() && !timer.contains("stage"))
                return new Step(pick,0,(long)elapsed(timer,owner,job)*UNIT+fraction(timer),false);
            if(c.staged() && stage>=1 && stage<=3) for(var o:c.options()) {
                if(!o.id().toString().equals(timer.getString("option"))
                        || !o.signature().equals(timer.getString("signature"))) continue;
                int elapsed=timer.getInt("elapsed");
                if(elapsed>=0 && elapsed<c.work(stage,o))
                    return new Step(o,stage,(long)elapsed*UNIT+fraction(timer),true);
            }
        }
        boolean open=false;
        for(var o:c.options()) if(o.open(progress,owner)) {
            if(!open) pick=o;
            open=true;
            if(supplied(o,input)) { pick=o; break; }
        }
        return new Step(pick,c.staged()?1:0,0,false);
    }

    static Job select(Progress progress,UUID owner,ResourceLocation field,Map<ResourceLocation,Integer> limits) {
        var id = progress.active(owner);
        if (id == null) return null;
        var tech=Rules.get(id);
        if(field!=null && !tech.allows(limits)) return null;
        for (var p : tech.parts()) {
            int n = progress.completed(owner,id,p);
            if (n < p.cost().cycles() && p.accepts(field,limits)) return new Job(id,p,n);
        }
        return null;
    }

    public static int automatic(BlockEntity be,UUID placer,Container input,ResourceLocation field,
                                Map<ResourceLocation,Integer> limits,IntUnaryOperator supply) {
        var tag = be.getPersistentData();
        if (!tag.contains("tsuresearch:work")) tag.put("tsuresearch:work",new CompoundTag());
        var owner=Ownership.machine(be,placer);
        return run(be,tag.getCompound("tsuresearch:work"),owner,input,field,limits,n->{
            int delivered=supply.applyAsInt(n);
            return delivered>0 && !be.isRemoved() && Objects.equals(owner,Ownership.machine(be,placer)) ? delivered : 0;
        });
    }

    private static boolean same(CompoundTag tag,UUID owner,Job job) {
        return tag.hasUUID("owner") && owner.equals(tag.getUUID("owner"))
            && job.id.toString().equals(tag.getString("current"))
            && job.part.id().toString().equals(tag.contains("part") ? tag.getString("part") : Rules.DEFAULT.toString());
    }
    static int elapsed(CompoundTag tag,UUID owner,Job job) {
        return same(tag,owner,job) ? Math.clamp(tag.getInt("elapsed"),0,job.part.cost().experiment()-1) : 0;
    }

    // Keep elapsed readable by old consumers. The low 30 bits also fit a positive NBT int.
    static final int UNIT=1<<30;
    static int fraction(CompoundTag tag) { return Math.clamp(tag.getInt("fraction"),0,UNIT-1); }

    // One engineering operation, possibly crossing multiple very short cycles of this part.
    // The operator returns the number of rigs behind an actually delivered base pulse, else zero.
    static boolean modular(Progress progress,CompoundTag timer,UUID owner,Container input,
                           ResourceLocation field,IntUnaryOperator pulse) {
        return modular(progress,timer,owner,input,field,pulse,()->0);
    }
    static boolean modular(Progress progress,CompoundTag timer,UUID owner,Container input,
                           ResourceLocation field,IntUnaryOperator pulse,java.util.function.IntSupplier bonus) {
        var job=owner==null ? null : select(progress,owner,field,Rules.RC1);
        var step=job==null?null:preview(progress,timer,owner,job,input);
        boolean ready=step!=null && step.ready(progress,owner,input);
        int n=pulse.applyAsInt(ready?1:0);
        if(!ready || n<1 || n>8 || !valid(progress,owner,field,Rules.RC1,job,step,input)) return false;

        // Budget is base time, NOT accelerated work. Convert only the time spent on each stage.
        long budget=UNIT;
        boolean legacyConverted=false;
        int percent=-1;
        while(budget>0) {
            if((step.stage==0 || step.stage==3) && percent<0) {
                percent=bonus.getAsInt();
                if(!valid(progress,owner,field,Rules.RC1,job,step,input)) return false;
            }
            double rigs=StrictMath.sqrt(n);
            long rate=switch(step.stage) {
                case 1 -> UNIT;
                case 2 -> Math.round(rigs*UNIT);
                case 3 -> (long)Math.ceil((double)UNIT*(100+percent)/100);
                default -> percent==0?Math.round(rigs*UNIT):(long)Math.ceil(rigs*UNIT*(100+percent)/100);
            };
            long need=(long)step.work(job)*UNIT-step.credit;
            // Legacy cycles have a single constant rate. Carry their exact low bits.
            if(step.stage==0) {
                if(!legacyConverted) {
                    budget=rate;
                    legacyConverted=true;
                }
                rate=UNIT;
            }
            long delivered=budget*rate/UNIT;
            if(delivered<need) {
                recordTime(timer,owner,job,step,step.credit+delivered);
                break;
            }
            // need <= delivered: product fits even for the longest supported stage.
            budget-=Math.ceilDiv(need*UNIT,rate);
            if(step.stage==1 || step.stage==2) {
                step=new Step(step.option,step.stage+1,0,true);
                if(budget==0) recordTime(timer,owner,job,step,0);
                continue;
            }
            recordTime(timer,owner,job,null,0);
            debit(progress,owner,job,input,step.option);
            if(budget==0) break;
            var next=select(progress,owner,field,Rules.RC1);
            if(next==null || !next.id.equals(job.id) || next.part!=job.part) break;
            job=next;
            step=preview(progress,timer,owner,job,input);
            if(!step.ready(progress,owner,input)) break;
        }
        return true;
    }

    private static boolean valid(Progress progress,UUID owner,ResourceLocation field,
                                 Map<ResourceLocation,Integer> limits,Job job,Step step,Container input) {
        var current=select(progress,owner,field,limits);
        return current!=null && job.part==current.part && job.equals(current) && step.ready(progress,owner,input);
    }

    private static void recordTime(CompoundTag tag,UUID owner,Job job,Step step,long credit) {
        tag.putUUID("owner",owner);
        tag.putString("current",job.id.toString());
        tag.putString("part",job.part.id().toString());
        tag.putInt("elapsed",(int)(credit/UNIT));
        if(credit%UNIT==0) tag.remove("fraction");
        else tag.putInt("fraction",(int)(credit%UNIT));
        if(step==null || step.stage==0) {
            tag.remove("stage");
            tag.remove("option");
            tag.remove("signature");
        } else {
            tag.putInt("stage",step.stage);
            tag.putString("option",step.option.id().toString());
            tag.putString("signature",step.option.signature());
        }
    }

    static int run(BlockEntity be,CompoundTag tag,UUID owner,Container input,ResourceLocation field,
                   Map<ResourceLocation,Integer> limits,IntUnaryOperator supply) {
        if (!(be.getLevel() instanceof ServerLevel level) || be.isRemoved()) return 0;
        int used=cycle(Progress.get(level),tag,owner,input,field,limits,supply);
        if(used>0) be.setChanged();
        return used;
    }

    static int cycle(Progress progress,CompoundTag tag,UUID owner,Container input,ResourceLocation field,
                     Map<ResourceLocation,Integer> limits,IntUnaryOperator supply) {
        var job = owner == null ? null : select(progress,owner,field,limits);
        var step=job==null ? null : preview(progress,tag,owner,job,input);
        if(step==null || !step.ready(progress,owner,input)) {
            supply.applyAsInt(0);
            return 0;
        }
        int needed=step.work(job)-(int)(step.credit/UNIT);
        int work=Math.clamp(supply.applyAsInt(needed),0,needed);
        if(work==0 || !valid(progress,owner,field,limits,job,step,input)) return 0;
        if(work<needed) recordTime(tag,owner,job,step,step.credit+(long)work*UNIT);
        else if(step.stage==1 || step.stage==2)
            recordTime(tag,owner,job,new Step(step.option,step.stage+1,0,true),0);
        else {
            recordTime(tag,owner,job,null,0);
            debit(progress,owner,job,input,step.option);
        }
        return work;
    }

    private static void debit(Progress progress,UUID owner,Job job,Container input,Rules.Option option) {
        for (var entry : option.packs().entrySet()) {
            int remaining = entry.getValue();
            for (int i=0;i<slots(input) && remaining>0;i++) {
                var stack = input.getItem(i);
                if (usable(input,stack,entry.getKey())) {
                    int n = Math.min(remaining,stack.getCount());
                    stack.shrink(n);
                    remaining -= n;
                }
            }
        }
        progress.advance(owner,job.id,job.part);
        if(!option.packs().isEmpty()) input.setChanged();
    }
}
