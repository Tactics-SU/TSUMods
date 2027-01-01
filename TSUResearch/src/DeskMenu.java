package su.tactics.research;

import java.util.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.network.FriendlyByteBuf;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.*;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;

final class DeskMenu extends AbstractContainerMenu {
    private static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU,"tsuresearch");
    static final java.util.function.Supplier<MenuType<DeskMenu>> TYPE = MENUS.register("desk",
        () -> equipment(false));
    static final java.util.function.Supplier<MenuType<DeskMenu>> MONITOR = MENUS.register("monitor",
        () -> equipment(true));
    private static MenuType<DeskMenu> equipment(boolean monitor) {
        return IMenuTypeExtension.create((id,inv,b)->new DeskMenu(id,inv,new SimpleContainer(0),
            monitor,b==null ? List.of() : b.readList(FriendlyByteBuf::readResourceLocation)));
    }
    static final java.util.function.Supplier<MenuType<TreeMenu>> TREE = MENUS.register("tree",
        () -> IMenuTypeExtension.create((id,inv,b)->
            new TreeMenu(id,b.readBoolean(),b.readBoolean(),b.readBoolean(),TreeModel.read(b),null,null,null,null)));
    static final java.util.function.Supplier<MenuType<CenterMenu>> CENTER=MENUS.register("center",
        ()->IMenuTypeExtension.create((id,inv,b)->new CenterMenu(id,null,null,null,List.of(),0,1)));
    final boolean monitor;
    static void register(IEventBus bus) { MENUS.register(bus); }
    private final Container input;
    private final Player user;
    private final UUID openingTeam;
    private final Rules.Index rules=Rules.snapshot();
    // Vanilla data slots are signed shorts. Split all IDs and counters into two halves.
    private final SimpleContainerData data = new SimpleContainerData(2*76);
    private Rules.Part previewPart;
    private int browse; // 0 follows server choice; positive values only inspect prices
    // 0..4 current job, 5..22 item + cost this cycle, 23..31 equipment and name.
    // 32..58 available and remaining total per item, 59 legacy stock, 60 other work, 61 overflow.
    int pulseButton() { return value(31)>0 ? 2+value(31) : -1; }
    long needed(int row) {
        return Integer.toUnsignedLong(value(33+3*row)) | (long)value(34+3*row)<<32;
    }
    final List<ResourceLocation> names;
    ResourceLocation activeName() {
        int i=value(31)-1;
        return i>=0 && i<names.size() ? names.get(i) : null;
    }

    DeskMenu(int id,Inventory inv,Container input,boolean monitor) {
        this(id,inv,input,monitor,Rules.technologies().stream().sorted().toList());
    }
    private DeskMenu(int id,Inventory inv,Container input,boolean monitor,List<ResourceLocation> names) {
        super(monitor ? MONITOR.get() : TYPE.get(),id);
        this.names=names;
        this.monitor=monitor;
        this.input=input;
        user=inv.player;
        openingTeam=user instanceof ServerPlayer server ? Ownership.player(server) : null;
        // Requirements are never slots. The only addressable stacks belong to the player.
        if(!monitor) {
            for(int i=0;i<27;i++) addSlot(new Slot(inv,9+i,72+i%9*18,158+i/9*18));
            for(int i=0;i<9;i++) addSlot(new Slot(inv,i,72+i*18,216));
        }
        addDataSlots(data);
        refresh();
    }
    private void put(int index,int value) {
        data.set(index*2,value&65535);
        data.set(index*2+1,value>>>16);
    }
    int value(int index) { return (data.get(index*2)&65535) | data.get(index*2+1)<<16; }

    private void refresh() {
        if (!(user instanceof ServerPlayer player) || !(input instanceof Laboratory.Lab lab)) return;
        var owner=lab.manual() ? Ownership.player(player) : Ownership.machine(lab,lab.placer);
        var discipline=lab instanceof Laboratory.Mechanical m ? Laboratory.field(m.installed) : null;
        if (lab instanceof Laboratory.Mechanical machine) {
            put(30,machine.isEmpty()?0:1);
            var status=machine.last;
            int n=machine.installed==null ? 0 : machine.installed.count();
            put(64,discipline==null ? 0 : Rules.FIELDS.indexOf(discipline)+1);
            put(65,n);
            put(66,machine.installed!=null && machine.installed.state()==su.tactics.engineering.api.ModuleSnapshot.State.MIXED?1:0);
            boolean loaded=switch(status.state()) {
                case RUNNING,TOO_SLOW,OVERLOADED -> true;
                default -> false;
            };
            put(67,loaded ? Math.round(status.rpm()*machine.layout().impact()*n*10) : 0);
            put(23,status.state().ordinal()+1);
            put(24,Math.round(status.rpm()*10));
            var pos=status.problem();
            put(28,pos==null ? 0 : 1);
            if (pos!=null) {
                put(25,pos.getX());
                put(26,pos.getY());
                put(27,pos.getZ());
            }
            put(29,owner==null ? 1 : 0);
        }
        var progress=Progress.get(player.serverLevel());
        var active=owner==null?null:progress.active(owner);
        var job=active==null || (monitor && discipline==null)?null:Work.select(progress,owner,discipline,Rules.RC1);
        boolean foreign=monitor && owner!=null && !owner.equals(Ownership.player(player));
        put(31,foreign ? -1 : active==null ? 0 : Math.max(0,Collections.binarySearch(names,active)+1));
        put(59,lab.manual() && !lab.isEmpty()?1:0);
        put(69,0);
        put(73,0); // leaving a price preview for a legacy part must re-enable work
        if(job==null || job.part()!=previewPart) {
            previewPart=job==null?null:job.part();
            browse=0;
        }
        put(60,0);
        put(68,0);
        put(63,0);
        if(job==null) {
            put(0,0);
            if(active!=null && (!monitor || discipline!=null)) {
                var tech=Rules.get(active);
                for(var part:tech.parts()) {
                    if(progress.completed(owner,active,part)>=part.cost().cycles()) {
                        if(part.accepts(discipline,Rules.RC1)) put(63,1);
                        continue;
                    }
                    if(value(60)!=0) continue;
                    if(part.manual()) put(60,1);
                    else if(!tech.allows(Rules.RC1)) {
                        put(60,4);
                        put(61,tech.labLevel()); // no active job: ingredient overflow flag unused
                    } else if(Rules.supported(part.field(),part.limits())) {
                        put(60,2);
                        put(68,Rules.FIELDS.indexOf(part.field().equals(Rules.DEFAULT) ? Rules.MECHANICS : part.field())+1);
                    } else put(60,3);
                }
            }
            return;
        }
        var source=lab instanceof Laboratory.Mechanical m ? su.tactics.engineering.api.Engineering.input(m) : player.getInventory();
        var step=Work.preview(progress,lab.timer,owner,job,source);
        put(0,source!=null && step.ready(progress,owner,source)?1:2);
        put(1,job.paid());
        var cost=job.part().cost();
        put(2,cost.cycles());
        put(3,(int)(step.credit()/Work.UNIT));
        put(4,step.work(job));
        var totals=new LinkedHashMap<Item,Long>();
        var shown=browse==0?step.option():cost.options().get(browse-1);
        if(cost.staged()) {
            put(69,step.stage());
            put(70,cost.options().indexOf(step.option())+1);
            put(71,cost.options().size());
            put(72,step.locked()?1:0);
            put(73,browse);
            put(74,shown.open(progress,owner)?1:0);
            put(75,shown.preparation());
        }
        var next=shown.packs();
        for(var item:next.keySet()) totals.put(item,0L);
        if(cost.staged()) next.forEach((item,n)->totals.put(item,n.longValue()));
        else for(var part:Rules.get(active).parts()) {
            if(!part.accepts(discipline,Rules.RC1) || part.cost().staged()) continue;
            long left=part.cost().cycles()-progress.completed(owner,active,part);
            if(left>0) part.cost().options().getFirst().packs().forEach((item,n)->totals.merge(item,left*n,Long::sum));
        }
        put(61,totals.size()>9?1:0);
        int i=0;
        for(var e:totals.entrySet()) {
            if(i==9) break;
            put(5+2*i,Item.getId(e.getKey()));
            put(6+2*i,next.getOrDefault(e.getKey(),0));
            put(32+3*i,Work.available(source,e.getKey()));
            put(33+3*i,e.getValue().intValue());
            put(34+3*i,(int)(e.getValue()>>>32));
            i++;
        }
        put(62,i);
    }
    @Override public void broadcastChanges() { refresh(); super.broadcastChanges(); }
    @Override public boolean stillValid(Player player) {
        return player==user && input.stillValid(player) && (!(player instanceof ServerPlayer server)
            || input instanceof Laboratory.Lab lab && lab.getLevel()==server.serverLevel()
            && rules==Rules.snapshot() && Objects.equals(openingTeam,Ownership.player(server)));
    }
    @Override public boolean clickMenuButton(Player player,int button) {
        if (!(player instanceof ServerPlayer server) || player.containerMenu!=this
                || !stillValid(player) || player.isSpectator() || !(input instanceof Laboratory.Lab lab)) return false;
        if(!getCarried().isEmpty()) return false;
        if(button==1) {
            TreeMenu.open(server,lab);
            return true;
        }
        if(button==0 && value(69)>0) {
            browse=(browse+1)%(value(71)+1);
            broadcastChanges();
            return true;
        }
        if(!lab.manual() || browse!=0) return false;
        if(button==2) {
            if(!recover(lab,player.getInventory())) return false;
            // Synchronize through the active desk menu, including the backpack.
            broadcastChanges();
            return true;
        }
        var owner=Ownership.player(server);
        int index=button-3;
        if(owner==null || index<0 || index>=names.size() ||
                !names.get(index).equals(Progress.get(server.serverLevel()).active(owner))) return false;
        long tick=server.serverLevel().getGameTime();
        if (lab.lastPress==tick) return false;
        lab.lastPress=tick;
        boolean worked=Work.run(lab,lab.timer,owner,player.getInventory(),null,Map.of(),n->Math.min(1,n))>0;
        if(worked && lab.timer.getInt("elapsed")==0) broadcastChanges();
        return worked;
    }

    // Inventory.add can discard overflow in creative. Move only what fits, including partial stacks.
    static boolean recover(Container stock,Inventory inv) {
        boolean moved=false;
        for(int i=0;i<stock.getContainerSize();i++) {
            var stack=stock.getItem(i);
            for(int pass=0;pass<2 && !stack.isEmpty();pass++) {
                for(int j=0;j<Inventory.INVENTORY_SIZE && !stack.isEmpty();j++) {
                    var existing=inv.getItem(j);
                    if(pass==0) {
                        if(existing.isEmpty() || !ItemStack.isSameItemSameComponents(existing,stack)) continue;
                        int amount=Math.min(stack.getCount(),inv.getMaxStackSize(existing)-existing.getCount());
                        if(amount<=0) continue;
                        existing.grow(amount);
                        stack.shrink(amount);
                    } else {
                        if(!existing.isEmpty()) continue;
                        inv.setItem(j,stack.split(inv.getMaxStackSize(stack)));
                    }
                    moved=true;
                }
            }
        }
        if(moved) { stock.setChanged(); inv.setChanged(); }
        return moved;
    }
    @Override public ItemStack quickMoveStack(Player player,int index) {
        if(player!=user || monitor || index<0 || index>=slots.size()) return ItemStack.EMPTY;
        var slot=getSlot(index);
        if(!slot.hasItem() || !slot.mayPickup(player)) return ItemStack.EMPTY;
        var stack=slot.getItem();
        var before=stack.copy();
        if(!moveItemStackTo(stack,index<27?27:0,index<27?36:27,false)) return ItemStack.EMPTY;
        if(stack.isEmpty()) slot.setByPlayer(ItemStack.EMPTY);
        else slot.setChanged();
        slot.onTake(player,stack);
        return before;
    }
}
