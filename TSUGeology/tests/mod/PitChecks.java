package tsu.geology.mod;

import io.netty.buffer.Unpooled;
import net.minecraft.nbt.CompoundTag;
import java.util.Arrays;

public final class PitChecks {
    private static void check(boolean ok){if(!ok)throw new AssertionError();}
    private static int area(int r){
        int count=0;
        for(int z=1;z<=r;z++)for(int x=-r;x<=r;x++)if(x*x+z*z<=r*r)count++;
        return count;
    }
    public static void main(String[] args){
        check(Pit.parse("-64")==-64&&Pit.parse("−26")==-26&&Pit.parse("-")==Integer.MIN_VALUE);
        for(String s:new String[]{"", "e","1.0"," 2","000000000001", "99999999999"})check(Pit.parse(s)==Integer.MIN_VALUE);
        check(Pit.valid(13,5,-64,70,68)&&!Pit.valid(4,5,50,70,70)&&!Pit.valid(10,1,50,70,70));
        check(!Pit.valid(33,2,63,70,70)&&!Pit.valid(4,2,69,70,68)&&!Pit.valid(4,2,-65,70,68));
        var b=Unpooled.buffer();
        try{
            var order=new QuarryMenu.Order(101,2,31,7,-63);QuarryMenu.Order.CODEC.encode(b,order);
            check(QuarryMenu.Order.CODEC.decode(b).equals(order)&&!b.isReadable());
        }finally{b.release();}
        int total=0;int[] areas=new int[33];
        for(int r=2;r<=32;r++){
            areas[r]=area(r);check(Pit.area(r)==areas[r]);
            for(int d:new int[]{0,1})for(int[] f:new int[][]{{1,0},{0,1},{-1,0},{0,-1}}){
                boolean[][] seen=new boolean[65][65];
                for(int i=0;i<areas[r];i++){
                    var c=Pit.cell(r,d,i);int x=c.x(f[0],f[1])+32,z=c.z(f[0],f[1])+32;
                    check(!seen[x][z]);seen[x][z]=true;total++;
                }
                for(int x=-32;x<=32;x++)for(int z=-32;z<=32;z++)check(seen[x+32][z+32]==(x*x+z*z<=r*r&&x*f[0]+z*f[1]>0));
            }
        }
        var small=new Pit.Shape(4,2,8);int[] example=new int[8];
        for(int i=0;i<8;i++)example[i]=small.radius(i);
        check(Arrays.equals(example,new int[]{4,4,4,3,3,3,2,2})&&small.volume(8)==101);
        int cases=0;
        for(int top=4;top<=32;top++)for(int bottom=2;bottom<=top;bottom++)for(int h:new int[]{1,2,3,4,7,8,9,12,23,80,150,384}){
            var shape=new Pit.Shape(top,bottom,h);int prev=top,sum=0;
            check(shape.radius(0)==top&&(h==1||shape.radius(h-1)==bottom));
            for(int l=0;l<h;l++){
                int r=shape.radius(l);check(r<=prev&&r>=bottom);prev=r;sum+=areas[r];
                check(shape.at(l,0).equals(Pit.cell(r,l,0)));
            }
            check(sum==shape.volume(h)&&shape.radius(h)==bottom);cases++;
        }
        var tag=new CompoundTag();check(Pit.restore(tag,4,8).equals(small));
        tag.putInt("index",1);
        for(int r=4;r<=32;r++)for(int depth=0;depth<384;depth++){
            var old=Pit.restore(tag,r,80);int expected=Math.max(4,r-depth/8);
            check(old.height()==0&&old.size(depth)==areas[expected]);
            check(old.at(depth,areas[expected]-1).equals(Pit.cell(expected,depth,areas[expected]-1)));
        }
        // Saved 0.17.0 playtest: front south, anchor (-762,71,-672), tin at (-767,67,-661).
        tag.putInt("index",10);tag.putInt("layer",3);
        var cursor=Pit.restore(tag,12,71-59).at(tag.getInt("layer"),tag.getInt("index"));
        check(-762+cursor.x(0,1)==-767&&-671+cursor.z(0,1)==-661);
        tag.putInt("designLayers",0);tag.putInt("bottomRadius",4);check(Pit.restore(tag,4,8).size(7)==20);
        tag.putInt("designLayers",8);tag.putInt("bottomRadius",2);check(Pit.restore(tag,4,80).equals(small));
        System.out.println("Pit PASS: "+total+" positions, "+cases+" profiles, legacy cursor, signed input/packet, R4/2: "+Arrays.toString(example)+" = 101");
    }
}
