package su.tactics.tsupollution.observe.client;

import io.netty.buffer.Unpooled;
import java.util.*;
import su.tactics.tsupollution.observe.LandFrame;
import su.tactics.tsupollution.observe.LandFrame.Tile;
import su.tactics.tsupollution.observe.Cloud;
import su.tactics.tsupollution.api.PollutionAPI;

public final class LandCheck {
    static PollutionAPI.Land consumer(net.minecraft.server.level.ServerLevel level){return PollutionAPI.land(level,1,-1);}
    public static void main(String[] args){
        var list=new ArrayList<Tile>();
        for(int i=0;i<625;i++)list.add(new Tile(1.3f,i/624f,i==0));
        var packet=new LandFrame("minecraft:overworld",80,-13,-13,list);
        var buf=Unpooled.buffer();
        try {
            LandFrame.CODEC.encode(buf,packet);assert buf.readableBytes()==2536:buf.readableBytes();
            var copy=LandFrame.CODEC.decode(buf);assert !buf.isReadable();
            assert copy.get(-13,-13).estimated()&&copy.get(12,11)==null;
            assert LandColors.color(1,copy.get(-13,-13))==LandColors.UNKNOWN;
            for(int i=1;i<625;i++){
                var t=copy.cells().get(i);assert Math.abs(t.damage()-i/624.)<.00001;
                assert Math.abs(t.current()-1.3*(1-.75*i/624.))<.00002;
            }
            assert LandColors.color(2,copy.get(11,11))==LandColors.PALETTE[1][0];
            var air=new MapFrame(new Cloud("minecraft:overworld",80,List.of(new Cloud.Cell(-1,-1,30))));
            var grid=Terrain.Grid.build(-13,-13,air,copy);
            assert grid.at(-1,-1)==0x66;
            assert Terrain.Grid.build(-13,-13,null,null)==null;
            assert Terrain.Grid.build(-13,-13,null,copy).at(-1,-1)==0x60;
            assert Terrain.Grid.build(-13,-13,air,null).at(-1,-1)==6;
            assert Math.abs(grid.sample(-1,-8,0)-grid.sample(0,-8,0))<.04;
            assert Terrain.color(0x80213456,true,0)==0x80213456;
            assert Terrain.color(0xff2080ff,true,1)==0xff339622;
            for(int rgb:new int[]{0xff33bb33,0x80a86724,0x0052abfc,0xffdddddd}){
                assert Terrain.color(rgb,false,0)==rgb;
                int previous=255;
                for(int i=0;i<=12;i++){
                    int plant=Terrain.color(rgb,false,i/12f),water=Terrain.color(rgb,true,i/12f);
                    assert (plant>>>24)==(rgb>>>24)&&(water>>>24)==(rgb>>>24);
                    int r=plant>>16&255,g=plant>>8&255,b=plant&255;
                    int chroma=Math.max(r,Math.max(g,b))-Math.min(r,Math.min(g,b));
                    assert chroma<=previous;previous=chroma;
                    if(i>=10){
                        assert chroma==0;
                        assert (water>>8&255)>Math.max(water>>16&255,water&255)+80;
                    }
                }
            }
            assert Terrain.color(0x204020,false,1)<Terrain.color(0xa0e0a0,false,1);
            System.out.println("PASS ash: monotone desaturation, neutral scars, luma, green water and alpha");
            buf.readerIndex(0);buf.writerIndex(buf.writerIndex()-1);
            try{LandFrame.CODEC.decode(buf);throw new AssertionError();}catch(IndexOutOfBoundsException expected){}
        }finally{buf.release();}
        System.out.println("PASS Land13: 625 tiles, 2536 B, limits, negative coordinates, damage, capacity, independent tints and interpolation");
    }
}
