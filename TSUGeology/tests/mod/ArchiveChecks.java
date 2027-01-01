package tsu.geology.mod;

import java.util.*;
import java.io.*;
import net.minecraft.nbt.*;
import static tsu.geology.mod.MapChecks.check;

final class ArchiveChecks {
    static CompoundTag roundTrip(CompoundTag t)throws IOException{
        var out=new ByteArrayOutputStream();NbtIo.write(t,new DataOutputStream(out));
        return NbtIo.read(new DataInputStream(new ByteArrayInputStream(out.toByteArray())));
    }
    private static void rotatingMap(){
        long second=1_000_000_000L;
        int cell=16*32+16;
        for(int mask=0;mask<8;mask++){
            var data=Scan.blank();var expected=new ArrayList<Integer>();
            for(int m=0;m<3;m++)if((mask&(1<<m))!=0){
                data[m*1024+cell]=(byte)new int[]{1,55,-99}[m];expected.add(m);
            }else if(m==1||mask==0)data[m*1024+cell]=0;
            var grid=new FieldAtlas.Grid(0,UUID.randomUUID(),net.minecraft.core.BlockPos.ZERO,data);
            var atlas=new FieldAtlas(List.of(grid),3);
            check(atlas.cycling()==(expected.size()>1));
            for(int i=0;i<6;i++){
                var frame=atlas.frame(second*i);check(frame==atlas.frame(second*(i+1)-1));
                var hit=frame.pick(64,64,3);check(hit!=null&&hit.equals(frame.samples.getLast()));
                check(expected.isEmpty()?hit.value()==0:hit.method()==expected.get(i%expected.size()));
                check(frame.pick(128,64,3)==null);
            }
            for(int m=0;m<3;m++){
                var single=new FieldAtlas(List.of(grid),m);check(single==single.frame(3*second)&&!single.cycling());
                var hit=single.pick(64,64,m);check(data[m*1024+cell]==-128?hit==null:hit.method()==m);
            }
        }
        var first=Scan.blank();var shifted=Scan.blank();
        first[cell]=2;first[cell+1024]=81;first[cell+2048]=-93;
        shifted[cell]=22;shifted[cell+1024]=0;shifted[cell+2048]=-4;
        var a=new FieldAtlas.Grid(0,UUID.randomUUID(),net.minecraft.core.BlockPos.ZERO,first);
        var b=new FieldAtlas.Grid(1,UUID.randomUUID(),new net.minecraft.core.BlockPos(6,0,0),shifted);
        var atlas=new FieldAtlas(List.of(a,b),3);
        for(int i=0;i<3;i++){
            var f=atlas.frame(i*second);var hit=f.pick(12,65,3);
            check(hit.method()==i&&hit.grid()==(i==0?b:a)&&hit.equals(f.samples.getLast()));
            check(f.course(12,65).ref().equals(hit.grid().ref()));
            check(f.pick(1,65,3).method()==i&&f.pick(129,65,3).value()!=0);
        }
        check(atlas.frame(0)==atlas.frame(3*second));
        // Two stations 6 m apart at ~20 GUI pixels per 128 m (the 0.12.4 screenshot).
        var close=new ArrayList<>(List.of(a,b));FieldAtlas.align(close,20.25/128);
        var overview=new FieldAtlas(close,3);var hit=overview.pick(1,65,3);
        check(hit.grid().ref().equals(b.ref())&&hit.drawX()==64&&hit.x()==70);
        check(overview.course(1,65).param()==b.index()*1024+cell);
        check(overview.pick(128,65,3)==null&&overview.frame(second).pick(1,65,3).method()==1);
        var zoom=new ArrayList<>(List.of(a,b));FieldAtlas.align(zoom,.25);
        check(zoom.equals(List.of(a,b))&&atlas.pick(1,65,3).grid()==a);
        var far=new FieldAtlas.Grid(2,UUID.randomUUID(),new net.minecraft.core.BlockPos(0,0,9),shifted);
        var distant=new ArrayList<>(List.of(a,far));FieldAtlas.align(distant,.01);check(distant.get(1)==far);
        System.out.println("Overview PASS: 6 m aligned, exact course, zoom and 9 m unchanged");
        System.out.println("Layer cycle PASS: 8 masks, 1s, fixed filters, shifted grids, zero, signed values, course");
    }
    static void details()throws IOException{
        var id=UUID.randomUUID();var store=new FieldStore(new CompoundTag());var gp=new CompoundTag();
        var coarse=Scan.blank();coarse[528]=6;var fine=Detail.blank();int k=Detail.node(528,13);fine[k]=-23;
        check(store.update(gp,id,0,coarse,fine,1).added()==2);var before=roundTrip(gp);
        fine[k+1]=0;check(store.update(gp,id,0,coarse,fine,2).added()==1);
        check(store.update(gp,id,0,coarse,fine,3).added()==0);
        check(store.copy(gp,UUID.randomUUID(),123,coarse,4));
        store=new FieldStore(roundTrip(store.save(new CompoundTag(),null)));
        var page=gp.getList("gpArchive",10).getCompound(0);var ref=page.getUUID("ref");
        check(Arrays.equals(store.detail(page),fine)&&store.detail(before.getList("gpArchive",10).getCompound(0))[k+1]==-128);
        int code=Archive.LIMIT*1024+k;check(!store.navigate(gp,code,UUID.randomUUID())&&!store.navigate(gp,code+2,ref));
        check(store.navigate(gp,code,ref)&&gp.getInt("gpTarget")==1024+k);
        var base=net.minecraft.core.BlockPos.ZERO;
        var atlas=new FieldAtlas(List.of(new FieldAtlas.Grid(0,ref,base,coarse),new FieldAtlas.Grid(0,ref,base,fine)),3);
        check(atlas.pick(79,64,3).half()==64&&atlas.pick(80,64,3).value()==-23&&atlas.pick(112,64,3).value()==0);
        check(atlas.course(96,64).param()==code&&Detail.targetX(gp.getInt("gpTarget"))==96&&Detail.targetZ(gp.getInt("gpTarget"))==64);
        var b=io.netty.buffer.Unpooled.buffer();StationNet.Sheet.CODEC.encode(b,new StationNet.Sheet(ref,coarse,fine));
        check(Arrays.equals(StationNet.Sheet.CODEC.decode(b).fine(),fine)&&!b.isReadable());b.release();
        var damaged=store.save(new CompoundTag(),null);damaged.remove("d:"+ref);var intact=gp.copy();
        check(!new FieldStore(damaged).copy(gp,id,0,coarse,6)&&intact.equals(gp));
        System.out.println("Detail archive PASS: revisions, overlap, reload, fine course, packet, missing snapshot");
    }
    static void run()throws IOException{
        rotatingMap();
        details();
        var config=new Properties();FieldTrace.configure(config);check(!FieldTrace.enabled);
        byte[] mixed=Scan.blank();check(Archive.dominant(mixed,3,0)==-1);
        mixed[1024]=0;check(Archive.dominant(mixed,3,0)==1);
        mixed[0]=-33;mixed[2048]=21;check(Archive.dominant(mixed,3,0)==0&&Archive.dominant(mixed,2,0)==2);
        check(FieldTrace.stats(mixed).endsWith("MAG=1/1 EM=1/0 GR=1/1"));
        var first=Scan.blank();Arrays.fill(first,0,65,(byte)0);var more=first.clone();Arrays.fill(more,65,112,(byte)12);
        check(FieldTrace.delta(first,more).equals("added=47 changed=0"));
        check(FieldTrace.delta(more,first).equals("added=0 changed=0"));
        var old=new CompoundTag();var id=UUID.randomUUID();long base=-92442L;
        byte[] raw=new byte[3072];Arrays.fill(raw,(byte)-128);
        int edge=15*32; // -1984, -64: outer ring measured under 0.11.1
        raw[edge]=-97;raw[1024+edge]=0;raw[2048+edge]=100;
        old.putUUID("gpStation",id);old.putLong("gpBase",base);old.putByteArray("gpSheet",raw);
        old.putInt("gpFE",8282);old.putBoolean("gpOnline",true);
        var t=roundTrip(old);var page=Archive.read(t).getFirst();check(Arrays.equals(page.cells(),raw));
        page.cells()[edge]=0;check(t.equals(old));
        check(Archive.merge(t,id,base,Scan.blank(),101));t=roundTrip(t);
        check(!t.contains("gpSheet")&&!t.contains("gpOnline")&&t.getInt("gpFE")==8282);
        page=Archive.read(t).getFirst();check(Arrays.equals(raw,page.cells())&&page.time()==101&&page.id().equals(id)&&page.base()==base);
        for(int i=0;i<5;i++){
            var bad=t.copy();var list=bad.getList("gpArchive",Tag.TAG_COMPOUND);
            switch(i){
                case 0->bad.putInt("gpVersion",2);
                case 1->list.getCompound(0).remove("id");
                case 2->list.getCompound(0).putByteArray("data",new byte[8]);
                case 3->list.add(list.getCompound(0).copy());
                case 4->list.getCompound(0).putByteArray("data",Archive.pack(new byte[3073]));
            }
            var before=bad.copy();check(Archive.read(bad).isEmpty()&&!Archive.merge(bad,id,base,raw,102)&&bad.equals(before));
        }
        var station=new CompoundTag();station.putByteArray("sheet",raw);station.putInt("fe",3000);station.putInt("method",2);
        station.putInt("sector",6);station.putInt("credit",47);station.putBoolean("run",true);
        var scan=new Scan();check(GS.supported(station));GS.read(roundTrip(station),scan);
        var saved=new CompoundTag();GS.write(saved,scan);check(GS.supported(saved)&&saved.getInt("sheetVersion")==1);
        check(Arrays.equals(raw,saved.getByteArray("sheet"))&&scan.energy==3000&&scan.method==2&&scan.sector==6&&scan.run&&scan.credit==47);
        saved.putInt("sheetVersion",2);check(!GS.supported(saved));
        var store=new FieldStore(new CompoundTag());var gp=old.copy();var id2=UUID.randomUUID();
        var second=Scan.blank();second[495]=-60;
        check(store.copy(gp,id2,base+13,second,110));var duplicate=roundTrip(gp);
        var incoming=Scan.blank();incoming[512]=65;check(store.copy(gp,id,base,incoming,121));incoming[512]=0;
        store=new FieldStore(roundTrip(store.save(new CompoundTag(),null)));
        var all=Archive.read(store.expand(roundTrip(gp)));check(all.size()==2&&all.getFirst().cells()[edge]==-97&&all.getFirst().cells()[512]==65);
        check(all.getLast().cells()[495]==-60&&Archive.read(store.expand(duplicate)).getFirst().cells()[512]==-128);
        var ref=gp.getList("gpArchive",10).getCompound(1).getUUID("ref");
        check(!store.navigate(gp,1024+495,UUID.randomUUID())&&!store.navigate(gp,1024+494,ref));
        check(store.navigate(gp,1024+495,ref)&&gp.getInt("gpTarget")==495&&gp.getLong("gpBase")==base+13&&gp.getUUID("gpStation").equals(id2));
        var missing=new FieldStore(new CompoundTag());var intact=gp.copy();check(!missing.copy(gp,id,base,raw,200)&&gp.equals(intact));
        check(!gp.toString().contains("[B;")&&Arrays.equals(store.selected(gp),second));
        var buf=io.netty.buffer.Unpooled.buffer();
        var packet=new StationNet.Sheet(id2,store.selected(gp));StationNet.Sheet.CODEC.encode(buf,packet);
        check(buf.readableBytes()==3090);var decoded=StationNet.Sheet.CODEC.decode(buf);
        check(decoded.ref().equals(id2)&&Arrays.equals(decoded.cells(),second)&&!buf.isReadable());buf.release();
        for(int j=2;j<Archive.LIMIT;j++)check(store.copy(gp,id,base+j,second,j));
        var full=gp.copy();check(!store.copy(gp,id,base+100,second,121)&&full.equals(gp));
        check(store.copy(gp,id,base,second,122)&&store.selected(gp)[edge]==-97);
        check(Archive.known(second,3,495)&&!Archive.known(second,1,495)&&!Archive.known(second,3,494));
        check(Archive.color(0,-95)==Archive.color(0,95)&&Archive.color(0,95)!=Archive.color(1,95));
        System.out.println("FieldStore PASS: A/B/A, shifted grids, independent item, world reload, missing references");
        System.out.println("Archive v1 PASS: legacy GP/GS, signed outer ring, NBT, corrupt and future records");
    }
}
