package tsu.geology.sim;

import tsu.geology.Geology;
import tsu.geology.Geology.*;

/** Synthetic terrain and bounded local snapshot. All coordinates are in blocks. */
final class Scene {
    static final int SIZE=192, HALF=SIZE/2, LOW=-64, HIGH=95, HEIGHT=HIGH-LOW+1;
    static final byte AIR=0, ROCK=1, CAVE=2, BED=3, FE=4, NI=5;
    final Profile profile;
    final int centerX,centerZ;
    final String[] ores;
    final int[] counts;
    private static final int[] PALETTE={0xff9754,0x55ead2,0xf5ed91,0xd398ff,0x83baff,0xff739b,
            0xb5e842,0xffffff,0xdfbb96,0x85e08a,0xe68cda,0xe9a26c};
    int color(byte m) { return m<FE ? Atlas.COLORS[m] : PALETTE[m-FE]; }
    String label(int m) { return m<FE ? new String[]{"Воздух","Порода","Пещера","Бедрок"}[m] : ores[m-FE]; }
    final byte[] blocks = new byte[SIZE*SIZE*HEIGHT];
    final int[] reserves = new int[SIZE*SIZE];
    final Ground[] ground = new Ground[SIZE*SIZE];
    int iron, nickel, exposed, eligible;
    int minY=HIGH, maxY=LOW;

    record Ground(int surface, int floor, double tunnel, double radius2) implements Column {
        byte material(int y) {
            if (y>surface) return AIR;
            if (y<floor) return BED;
            return (y-tunnel)*(y-tunnel) < radius2 ? CAVE : ROCK;
        }
        public boolean replaceable(int y) { return material(y)==ROCK; }
    }
    static Ground terrain(int x,int z,long seed) {
        double phase = (seed & 1023) * .006;
        int surface = 68 + (int)StrictMath.round(9*StrictMath.sin(x*.056+phase)
                + 6*StrictMath.cos(z*.085-phase) + 4*StrictMath.sin((x+z)*.11));
        double offset = z - 11*StrictMath.sin(x*.09+phase);
        return new Ground(surface, LOW+1+Math.floorMod(x*31+z*13+seed,4),
                8 + 9*StrictMath.sin(x*.075), 42-offset*offset*.55);
    }
    static int index(int x,int z) { return (z+HALF)*SIZE+x+HALF; }
    byte at(int x,int y,int z) { return blocks[index(x,z)*HEIGHT+y-LOW]; }
    Scene(Profile p) { this(p,null,p.seed()); }
    Scene(tsu.geology.Region.Deposit d,long worldSeed) { this(d.family().profile(d.seed()),d,worldSeed); }
    /** Field sections include neighbouring bodies and quarry cuts, just like the receiver. */
    Scene(Prospecting world,tsu.geology.Region.Deposit d) {
        profile=d.family().profile(d.seed());centerX=d.x();centerZ=d.z();
        var ids=java.util.List.of("Fe","Cu","Coal");
        ores=ids.toArray(String[]::new);counts=new int[ores.length];
        for(int z=-HALF;z<HALF;z++)for(int x=-HALF;x<HALF;x++){
            int k=index(x,z),wx=centerX+x,wz=centerZ+z;
            var c=terrain(wx,wz,world.seed);
            ground[k]=new Ground(world.surface(wx,wz),c.floor(),c.tunnel(),c.radius2());
            for(int y=LOW;y<=HIGH;y++)blocks[k*HEIGHT+y-LOW]=ground[k].material(y);
        }
        for(var b:world.nearby(centerX,centerZ,HALF)){
            int x=b.x()-centerX,z=b.z()-centerZ;
            if(x>=-HALF&&x<HALF&&z>=-HALF&&z<HALF)place(x,b.y(),z,ids.indexOf(b.ore()));
        }
    }
    private Scene(Profile p,tsu.geology.Region.Deposit d,long worldSeed) {
        profile=p;
        centerX=d==null?0:d.x();centerZ=d==null?0:d.z();
        ores=d==null ? new String[]{"Железо","Никель"} : d.family().ores().ids().toArray(String[]::new);
        counts=new int[ores.length];
        Geology geo = new Geology(p,d!=null&&tsu.geology.Starter.is(d));
        for (int z=-HALF; z<HALF; z++) for (int x=-HALF; x<HALF; x++) {
            int k=index(x,z);
            Ground c=ground[k]=terrain(x+centerX,z+centerZ,worldSeed);
            Body body=geo.body(x,z,c);
            for (int y=LOW; y<=HIGH; y++) {
                byte m=c.material(y);
                blocks[k*HEIGHT+y-LOW]=m;
                if (m==ROCK && body.contains(y)) eligible++;
            }
        }
        for (int cz=(centerZ-HALF)>>4;cz<=(centerZ+HALF-1)>>4;cz++)
            for(int cx=(centerX-HALF)>>4;cx<=(centerX+HALF-1)>>4;cx++) {
                if(d==null) geo.generate(cx,cz,(x,z)->ground[index(x,z)],
                    (x,y,z,ore)->place(x,y,z,ore==Ore.IRON?0:1));
                else d.generate(cx,cz,(x,z)->terrain(x,z,worldSeed),
                    (x,y,z,i)->{if(x>=centerX-HALF && x<centerX+HALF && z>=centerZ-HALF && z<centerZ+HALF) place(x-centerX,y,z-centerZ,i);});
            }
    }
    private void place(int x,int y,int z,int component) {
        int k=index(x,z);
        if (at(x,y,z)!=ROCK) throw new IllegalStateException("Not replaceable");
        blocks[k*HEIGHT+y-LOW]=(byte)(FE+component);
        counts[component]++;
        reserves[k]++;
        if (y==ground[k].surface) exposed++;
        iron=counts[0]; nickel=counts.length>1?counts[1]:0;
        minY=Math.min(minY,y); maxY=Math.max(maxY,y);
    }
}
