package tsu.geology.mod;

import java.util.*;
import tsu.geology.mod.api.DepositMark;
import static tsu.geology.mod.AtlasData.*;

/** Incremental engineering view. One terrain prediction per lens, never per pixel. */
final class DeepSheet {
    private final DeepModel model;
    final MapSheet.View view;
    private final Iterator<DeepModel.Site> sites;
    private final List<DepositMark> marks=new ArrayList<>();
    private final List<Field> fields=new ArrayList<>();
    private final int n;
    DeepSheet(DeepWorld world,MapSheet.View v){
        this(world.model,v,world.bodies());
    }
    DeepSheet(DeepModel m,MapSheet.View v,boolean bodies){
        model=m;view=v;
        var all=bodies?model.query(v.x()-v.rx(),v.z()-v.rz(),v.x()+v.rx()+1,v.z()+v.rz()+1):List.<DeepModel.Site>of();
        if(all.size()>MapSheet.LIMIT)throw new IllegalStateException("DEEP map bounds");
        n=Math.min(48,(int)Math.sqrt(MAX_PIXELS/Math.max(1,all.size())));sites=all.iterator();
    }
    boolean step(){
        if(!sites.hasNext())return true;
        var s=sites.next();var f=s.family();var lens=model.lens(s);
        var pixels=new byte[3*n*n];boolean any=false,cut=false;
        for(int j=0;j<n;j++)for(int i=0;i<n;i++){
            int x=s.x()+(2*i+1)*f.width()/(2*n)-f.width()/2,z=s.z()+(2*j+1)*f.length()/(2*n)-f.length()/2;
            var b=lens.body(x,z);if(b.bottom()>b.top())continue;
            if(!model.allowed(x>>4,z>>4)){cut=true;continue;}
            int k=3*(i+j*n);any=true;
            pixels[k]=(byte)Math.clamp(lens.anchor-b.top(),0,255);pixels[k+1]=(byte)(1+b.top()-b.bottom());pixels[k+2]=(byte)f.fill();
        }
        if(any){
            String mix=String.join("/",f.parts().stream().map(p->p.mineral().name()).toList());
            marks.add(new DepositMark(s.x(),s.z(),f.width(),f.length(),mix,false));
            fields.add(new Field(Math.floorDiv(s.x(),1152)*1152+576,Math.floorDiv(s.z(),1152)*1152+576,576,
                f.name()+(cut?" · срез":""),false,mix,n,pixels));
        }
        return !sites.hasNext();
    }
    MapSheet finish(){
        var grid=new short[GRID*GRID];String[] labels={"Щит","Бассейн","Дуга","Внутриконтинентальная"};
        int[] colors={0x926558,0x535f83,0x976736,0x508355};var groups=new ArrayList<Province>();
        for(int i=0;i<4;i++)groups.add(new Province(labels[i],colors[i],"DEEP"));
        for(int j=0;j<GRID;j++)for(int i=0;i<GRID;i++)grid[i+j*GRID]=(short)model.province(
            view.x()-view.rx()+(2*i+1)*view.rx()/GRID,view.z()-view.rz()+(2*j+1)*view.rz()/GRID);
        return new MapSheet(view,marks,false,new AtlasData(groups,grid,List.copyOf(fields)));
    }
}
