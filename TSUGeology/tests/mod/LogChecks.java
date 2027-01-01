package tsu.geology.mod;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import static tsu.geology.mod.MapChecks.check;

final class LogChecks {
    static Bore newHole(){var b=new Bore();b.samples.addAll(List.of("rock","+Cu"));return b;}
    static void run()throws Exception{
        var near=newHole();near.packed();near.energy=120;near.toggle(false);near.step(1,i->Bore.STOP);
        check(near.canPack()&&near.bottom&&near.energy==120&&near.size()==2);
        near=Bore.load(near.save());check(near.canPack());near.packed();check(!Bore.load(near.save()).canPack());
        var empty=new Bore();empty.energy=8;empty.toggle(true);empty.step(1,i->Bore.STOP);check(!empty.canPack());
        System.out.println("Stop PASS: new stop after packing, persisted once; no empty box");
        var b=new Bore();b.samples.addAll(List.of("soil","rock","air","fluid","lost"));
        var at=new BlockPos(-95,85,31);var first=CoreCodec.encode(b,at,100);var shortCore=CoreCodec.decode(first).orElseThrow();
        b.samples.addAll(List.of("+Cu","+Cu","hard"));var last=CoreCodec.encode(b,at,120);var deep=CoreCodec.decode(last).orElseThrow();
        var east=CoreCodec.decode(CoreCodec.encode(newHole(),at.offset(3,-11,4),130)).orElseThrow();
        var south=CoreCodec.decode(CoreCodec.encode(newHole(),at.offset(3,10,16),140)).orElseThrow();
        check(Transect.links(shortCore,east).isEmpty());
        check(Transect.links(deep,east).equals(List.of(new Transect.Link("+Cu",80,73))));
        check(Arrays.equals(Transect.distances(List.of(deep,east,south)),new double[]{0,5,17}));
        var gp=new CompoundTag();var store=new FieldStore(new CompoundTag());var box=first.copy();
        check(store.recordCore(gp,last)==1&&store.recordCore(gp,first)==1&&store.recordCore(gp,first)==0&&box.equals(first));
        check(store.copy(gp,UUID.randomUUID(),42,Scan.blank(),1));
        store=new FieldStore(ArchiveChecks.roundTrip(store.save(new CompoundTag(),null)));gp=ArchiveChecks.roundTrip(gp);
        check(store.core(gp,0,shortCore.sample())==null&&store.core(new CompoundTag(),0,deep.sample())==null);
        check(CoreCodec.decode(store.core(gp,1,shortCore.sample())).orElseThrow().equals(shortCore));
        check(CoreRecords.collapse(List.of(deep,shortCore)).equals(List.of(deep)));
        var buf=io.netty.buffer.Unpooled.buffer();StationNet.Core.CODEC.encode(buf,new StationNet.Core(store.core(gp,0,deep.sample())));
        check(CoreCodec.decode(StationNet.Core.CODEC.decode(buf).sample()).orElseThrow().equals(deep)&&!buf.isReadable());buf.release();
        var tampered=first.copy();tampered.getCompound("rbCore").putLong("time",1);
        check(store.recordCore(gp,tampered)<0&&store.recordCore(gp,new CompoundTag())<0);
        for(int i=2;i<FieldStore.CORE_LIMIT;i++)check(store.recordCore(gp,CoreCodec.encode(b,at,i))==1);
        var full=gp.copy();check(store.recordCore(gp,CoreCodec.encode(b,at,200))<0&&gp.equals(full));
        System.out.println("Core log PASS: duplicate, reverse order, reload, course sheet, item scope, codec, full and invalid");
    }
}
