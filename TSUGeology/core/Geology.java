package tsu.geology;

/** Algorithm 1: a single deposit around (0,0). No world or mutable RNG state. */
public final class Geology {
    public static final int VERSION = 1;
    public record Profile(long seed, int width, int length, int cover, int thickness,
                          int density, int nickel) {
        public Profile {
            range(width, 8, WorldPlan.MAX_SIDE); range(length, 8, WorldPlan.MAX_SIDE);
            range(cover, 0, 100); range(thickness, 1, 180);
            range(density, 0, 100); range(nickel, 0, 100);
        }
        private static void range(int n, int min, int max) {
            if (n < min || n > max) throw new IllegalArgumentException("Вне диапазона: " + n);
        }
    }
    public enum Ore { NONE, IRON, NICKEL }
    public interface Column {
        int surface();
        int floor(); // first layer above bedrock
        boolean replaceable(int y);
    }
    public interface Terrain { Column column(int x, int z); }
    public interface Sink { void place(int x, int y, int z, Ore ore); }

    private final Profile p;
    private final boolean starter;
    public Geology(Profile p) { this(p,false); }
    public Geology(Profile p,boolean starter) { this.p=p;this.starter=starter; }

    // SplitMix64 finalizer. Separate streams for shape, filling, and composition.
    private static long mix(long v) {
        v = (v ^ (v >>> 30)) * 0xbf58476d1ce4e5b9L;
        v = (v ^ (v >>> 27)) * 0x94d049bb133111ebL;
        return v ^ (v >>> 31);
    }
    private double sample(int x, int y, int z, long stream) {
        long k = p.seed + x * 0x9e3779b97f4a7c15L + z * 0xd1b54a32d192ed03L;
        return (mix(k + y * 0x632be59bd9b4e019L + stream) >>> 11) * 0x1.0p-53;
    }
    private static double lerp(double a, double b, double t) {
        return a + (b - a) * (t * t * (3 - 2 * t));
    }
    private double noise(int x, int z) {
        int i = x >> 4, j = z >> 4;
        double t = (x & 15) / 16.0;
        return lerp(lerp(sample(i,0,j,1), sample(i+1,0,j,1), t),
                    lerp(sample(i,0,j+1,1), sample(i+1,0,j+1,1), t), (z & 15) / 16.0);
    }
    public record Body(int top, int bottom) {
        public boolean contains(int y) { return y <= top && y >= bottom; }
    }
    public Body body(int x, int z, Column c) {
        double a = (2.0*x+1)/p.width, b = (2.0*z+1)/p.length;
        double r2 = a*a + b*b;
        if (r2 >= 1) return new Body(0, 1);
        double edge = r2 / (0.72 + 0.28 * noise(x,z));
        if (edge >= 1) return new Body(0, 1);
        int trim = (int) (0.5 * p.thickness * (1 - StrictMath.sqrt(1 - edge)));
        int roof = c.surface() - p.cover;
        if(starter) {
            // Shallow crown and a narrow, uninterrupted root. Preserve the old surface footprint.
            int head=Math.max(1,(int)Math.round(0.62*(p.thickness-2*trim)));
            int bottom=roof-trim-head+1;
            double root=0.081;
            if(edge<root) {
                int toe=-8-Math.floorMod(p.seed,9);
                bottom=Math.min(bottom,toe+(int)Math.round(8*edge/root));
            }
            return new Body(roof-trim,Math.max(c.floor(),bottom));
        }
        return new Body(roof - trim, Math.max(c.floor(), roof - p.thickness + 1 + trim));
    }
    public double probability(int y, Column c) {
        if (y <= c.floor()) return 1;
        double depth = (c.surface() - y) / (double)(c.surface() - c.floor());
        return (p.density + (100 - p.density) * depth) / 100;
    }
    public double mineral(int x, int y, int z, Column c, Body body) {
        if (!body.contains(y) || !c.replaceable(y) || sample(x,y,z,2) >= probability(y,c)) return -1;
        return sample(x,y,z,3);
    }
    public Ore ore(int x, int y, int z, Column c, Body body) {
        double v=mineral(x,y,z,c,body);
        if (v<0) return Ore.NONE;
        return v < p.nickel / 100.0 ? Ore.NICKEL : Ore.IRON;
    }
    public void generate(int chunkX, int chunkZ, Terrain terrain, Sink sink) {
        int nx=(p.width+31)/32, nz=(p.length+31)/32;
        if (chunkX < -nx || chunkX >= nx || chunkZ < -nz || chunkZ >= nz) return;
        for (int i=0; i<256; i++) {
            int x = chunkX*16 + (i & 15), z = chunkZ*16 + (i >> 4);
            Column c = terrain.column(x,z);
            Body body = body(x,z,c);
            for (int y=body.bottom; y<=body.top; y++) {
                Ore ore = ore(x,y,z,c,body);
                if (ore != Ore.NONE) sink.place(x,y,z,ore);
            }
        }
    }
}
