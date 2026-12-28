package su.tactics.retrogen;

import java.io.IOException;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.function.Predicate;
import net.minecraft.world.level.ChunkPos;

/** A bounded resident-only selection. Row-major bit (z-minZ)*width+x-minX.
 * No chunk objects, mutable sets, or promise to process other chunks on a later visit. */
record AreaScope(AreaScope.Bounds bounds, BigInteger members) {
    static final int LIMIT=1_874_999, MIN_BLOCK=-LIMIT*16, MAX_BLOCK=LIMIT*16+15, MAX_RADIUS=8;
    static ChunkPos at(int blockX,int blockZ) {
        if(blockX<MIN_BLOCK || blockX>MAX_BLOCK || blockZ<MIN_BLOCK || blockZ>MAX_BLOCK)
            throw new IllegalArgumentException("Block coordinates outside supported range");
        return new ChunkPos(Math.floorDiv(blockX,16),Math.floorDiv(blockZ,16));
    }
    sealed interface Bounds permits Radius,Corners {
        int minX(); int minZ(); int width(); int height();
        String selection(); String tokenPrefix();
        default int count() { return width()*height(); }
        default String describe() {
            int x=minX(),z=minZ(),endX=x+width()-1,endZ=z+height()-1;
            return selection()+" chunkBounds=["+x+","+z+".."+endX+","+endZ+"] blockBounds=["+(x*16)+","+(z*16)+".."+(endX*16+15)+","+(endZ*16+15)+"]";
        }
    }
    record Radius(int blockX,int blockZ,int radius) implements Bounds {
        Radius {
            var p=at(blockX,blockZ);
            if(radius<0 || radius>MAX_RADIUS || Math.abs(p.x)+radius>LIMIT || Math.abs(p.z)+radius>LIMIT)
                throw new IllegalArgumentException("Area exceeds supported bounds or radius (0.."+MAX_RADIUS+" chunks)");
        }
        public int minX() { return Math.floorDiv(blockX,16)-radius; }
        public int minZ() { return Math.floorDiv(blockZ,16)-radius; }
        public int width() { return 2*radius+1; }
        public int height() { return width(); }
        public String selection() { return "centerBlock="+blockX+","+blockZ+" radiusChunks="+radius; }
        public String tokenPrefix() { return "area="+blockX+","+blockZ+","+radius; } // retain original v5 bytes
    }
    record Corners(int x1,int z1,int x2,int z2) implements Bounds {
        Corners {
            var a=at(x1,z1); var b=at(x2,z2);
            if(Math.abs(b.x-a.x)>2*MAX_RADIUS || Math.abs(b.z-a.z)>2*MAX_RADIUS)
                throw new IllegalArgumentException("Area rectangle exceeds 17x17 chunks");
            if(x1>x2) { int swap=x1; x1=x2; x2=swap; }
            if(z1>z2) { int swap=z1; z1=z2; z2=swap; }
        }
        public int minX() { return Math.floorDiv(x1,16); }
        public int minZ() { return Math.floorDiv(z1,16); }
        public int width() { return Math.floorDiv(x2,16)-minX()+1; }
        public int height() { return Math.floorDiv(z2,16)-minZ()+1; }
        public String selection() { return "blockCorners=["+x1+","+z1+".."+x2+","+z2+"]"; }
        public String tokenPrefix() { return "corners="+x1+","+z1+","+x2+","+z2; }
    }
    AreaScope {
        if(members.signum()<0 || members.bitLength()>bounds.count()) throw new IllegalArgumentException("Area member outside bounds");
    }
    boolean contains(ChunkPos p) {
        int dx=p.x-bounds.minX(),dz=p.z-bounds.minZ(),w=bounds.width();
        return dx>=0 && dx<w && dz>=0 && dz<bounds.height() && members.testBit(dz*w+dx);
    }
    int size() { return members.bitCount(); }
    String token() { return bounds.tokenPrefix()+","+members.toString(16); }
    String digest(long seed) { return digest(seed,DimensionScope.OVERWORLD); }
    String digest(long seed,String dimension) {
        String prefix=DimensionScope.OVERWORLD.equals(dimension)?"resident-full/minecraft:overworld/v1":"resident-full/v2 "+dimension;
        return GuardLedger.hash((prefix+" "+seed+" "+token()).getBytes(StandardCharsets.US_ASCII));
    }
    static AreaScope parse(String token) throws IOException {
        try {
            boolean corners=token.startsWith("corners=");
            if(!corners && !token.startsWith("area=")) throw new IllegalArgumentException();
            String[] p=token.substring(corners?8:5).split(",",-1);
            if(p.length!=(corners?5:4)) throw new IllegalArgumentException();
            int x=Integer.parseInt(p[0]),z=Integer.parseInt(p[1]),third=Integer.parseInt(p[2]);
            Bounds b=corners?new Corners(x,z,third,Integer.parseInt(p[3])):new Radius(x,z,third);
            var scope=new AreaScope(b,new BigInteger(p[p.length-1],16));
            if(scope.size()==0 || !scope.token().equals(token)) throw new IllegalArgumentException();
            return scope;
        } catch(IllegalArgumentException e) { throw new IOException("Malformed frozen area membership",e); }
    }
    @FunctionalInterface interface LiveCheck { void check(ChunkPos p) throws IOException; }
    record Scan(AreaScope scope,int full,int reviewedFull,String firstRefusal) {
        String describe() { return scope.bounds.describe()+" candidates="+scope.bounds.count()+" residentFULL="+full+" reviewedNonexcludedFULL="+reviewedFull+
                " refusedByLiveChecks="+(reviewedFull-scope.size())+" frozenMembers="+scope.size()+(firstRefusal==null?"":" firstRefusal="+firstRefusal); }
    }
    static Scan freeze(Bounds b,Predicate<ChunkPos> full,Predicate<ChunkPos> reviewed,LiveCheck allowed) {
        BigInteger bits=BigInteger.ZERO; int n=0,r=0; String refusal=null;
        for(int i=0;i<b.count();i++) {
            var p=new ChunkPos(b.minX()+i%b.width(),b.minZ()+i/b.width());
            if(!full.test(p)) continue; n++;
            if(!reviewed.test(p)) continue; r++;
            try { allowed.check(p); } catch(IOException denied) { if(refusal==null) refusal=denied.getMessage(); continue; }
            bits=bits.setBit(i);
        }
        return new Scan(new AreaScope(b,bits),n,r,refusal);
    }
}
