package su.tactics.retrogen;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.world.level.ChunkPos;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;
import java.util.function.LongPredicate;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardCopyOption.*;
import static java.nio.file.StandardOpenOption.*;

/** Controller progress only; never a substitute for the per-rule mutation ledger. The small
 * atomic manifest commits an exact length and hash chain for a job-private append log. A
 * torn/extra/missing record is NOT interpreted as free budget. Resume audits it once, never
 * from chunk hooks or the tick loop. The world session lock excludes another server writer. */
final class LazyStore {
    // The original version AND mode stay in the chain seed for the job's whole lifetime.
    // V1-V4 remain historical. V5 is exclusively a bounded area: its approved bitset
    // fits in the manifest, is part of the progress chain seed and needs no sidecar.
    private static final String V1="tsuretrogen/lazy-overworld/v1", V2="tsuretrogen/lazy-overworld/v2", V3="tsuretrogen/lazy-overworld/v3", V4="tsuretrogen/lazy-overworld/v4", V5="tsuretrogen/lazy-overworld/v5";
    private static final String V6="tsuretrogen/lazy-dimension/v6";
    private record Encoding(String magic,SiteMode sites,boolean debug,AreaScope area,String dimensionKey) {
        Encoding(String magic,SiteMode sites,boolean debug) { this(magic,sites,debug,null,null); }
        Encoding(String magic,SiteMode sites,boolean debug,AreaScope area) { this(magic,sites,debug,area,null); }
        String suffix() {
            return switch (magic) {
                case V1 -> "";
                case V2 -> " ignoreClaims="+sites.ignoreClaims();
                case V3 -> " "+sites.fields();
                case V4 -> " "+sites.fields()+" debug="+debug;
                case V5 -> " "+sites.fields()+" debug="+debug+" "+area.token();
                case V6 -> " "+sites.fields()+" debug="+debug+" dimension="+dimensionKey+" "+(area==null?"historical":area.token());
                default -> throw new AssertionError(magic);
            };
        }
        private static boolean flag(String text,String key) throws IOException {
            if (text.equals(key+"=true")) return true;
            if (text.equals(key+"=false")) return false;
            throw new IOException("Invalid lazy-job mode field: "+text);
        }
        static Encoding parse(String[] f) throws IOException {
            if (f.length==10 && V1.equals(f[0])) return new Encoding(V1,SiteMode.NONE,false);
            if (f.length==11 && V2.equals(f[0])) return new Encoding(V2,SiteMode.claimsOnly(flag(f[10],"ignoreClaims")),false);
            if ((f.length==13 && V3.equals(f[0])) || (f.length==14 && V4.equals(f[0])))
                return new Encoding(f[0],new SiteMode(flag(f[10],"ignoreClaims"),flag(f[11],"ignoreStructures"),flag(f[12],"ignoreWaystones")),f.length==14 && flag(f[13],"debug"));
            if (f.length==15 && V5.equals(f[0])) return new Encoding(V5,new SiteMode(flag(f[10],"ignoreClaims"),flag(f[11],"ignoreStructures"),flag(f[12],"ignoreWaystones")),flag(f[13],"debug"),AreaScope.parse(f[14]));
            if (f.length==16 && V6.equals(f[0]) && f[14].matches("dimension=[0-9a-f]{64}"))
                return new Encoding(V6,new SiteMode(flag(f[10],"ignoreClaims"),flag(f[11],"ignoreStructures"),flag(f[12],"ignoreWaystones")),
                        flag(f[13],"debug"),"historical".equals(f[15])?null:AreaScope.parse(f[15]),f[14].substring(10));
            throw new IOException("Unknown lazy-job manifest version or mode");
        }
    }
    // The optional manifest reference is covered by the manifest/restart checksum, NOT the
    // original progress chain seed. Legacy frames and their approved scope stay byte-exact.
    record Meta(UUID id, String index, String policy, int scope, int cap, boolean active, int done, long blocks, String head, Encoding encoding, LazyExclusionFile.Ref exclusions) {
        SiteMode sites() { return encoding.sites(); }
        boolean debug() { return encoding.debug(); }
        AreaScope area() { return encoding.area(); }
        String describe() { return describe(SiteCapabilities.ALL); }
        String describe(SiteCapabilities capabilities) { return capabilities.describe(sites(),false)+" debug="+debug()+(area()==null?" scopeType=historical":" scopeType=frozen-resident-FULL "+area().bounds().describe()); }
        boolean ignoreClaims() { return sites().ignoreClaims(); }
        boolean withinFrozenArea(long key) { return area()==null || area().contains(new ChunkPos(key)); }
        int excluded() { return exclusions==null?0:exclusions.count(); }
        int remaining() { return scope-done-excluded(); }
        boolean complete() { return remaining()==0; }
        Meta mode(boolean running) { return new Meta(id,index,policy,scope,cap,running,done,blocks,head,encoding,exclusions); }
        Meta withExclusions(LazyExclusionFile.Ref ref) { return new Meta(id,index,policy,scope,cap,active,done,blocks,head,encoding,ref); }
    }
    private static final int FRAME = Long.BYTES + Integer.BYTES;
    private final Path dir;
    private final String dimension,dimensionKey;
    private final LazyExclusionFile exclusionFile;
    private record Pinned(UUID job,LazyExclusionFile.Ref ref,LazyExclusionFile.Snapshot snapshot) {
        boolean matches(Meta m) { return job.equals(m.id) && ref.equals(m.exclusions); }
    }
    private Pinned pinned;
    // Exact length and manifest are checked before mutation; generation also detects
    // out-of-band edits. The in-memory audited budget does not read mutable log bytes;
    // resume authenticates every byte, even a same-size rewrite in one FS clock tick.
    private java.util.Map<String,Object> generation;
    LazyStore(Path dir) { this(dir,DimensionScope.OVERWORLD); }
    LazyStore(Path dir,String dimension) {
        this.dir=dir; this.dimension=dimension; exclusionFile=new LazyExclusionFile(dir,dimension);
        dimensionKey=DimensionScope.OVERWORLD.equals(dimension)?null:DimensionScope.key(dimension);
    }
    private Encoding encoding(SiteMode sites,boolean debug,AreaScope area) {
        return dimensionKey==null?new Encoding(area==null?V4:V5,sites,debug,area):new Encoding(V6,sites,debug,area,dimensionKey);
    }
    private Path manifest() { return dir.resolve("lazy-job.v1"); }
    private Path log(UUID id) { return dir.resolve("lazy-" + id + ".progress.v1"); }
    private static final HexFormat HEX = HexFormat.of();
    private static MessageDigest sha() {
        try { return MessageDigest.getInstance("SHA-256"); } catch (NoSuchAlgorithmException ex) { throw new AssertionError(ex); }
    }
    private static String seed(UUID id, String index, String policy, int scope, int cap, Encoding encoding) {
        return HEX.formatHex(sha().digest((encoding.magic+" "+id+" "+index+" "+policy+" "+scope+" "+cap+encoding.suffix()).getBytes(StandardCharsets.US_ASCII)));
    }
    private static void directory(Path path) throws IOException {
        if (!Files.readAttributes(path, BasicFileAttributes.class, NOFOLLOW_LINKS).isDirectory()) throw new IOException("Not a directory: " + path);
    }
    private static void regular(Path path) throws IOException {
        if (!Files.readAttributes(path, BasicFileAttributes.class, NOFOLLOW_LINKS).isRegularFile()) throw new IOException("Not a regular file: " + path);
    }
    private static void sync(Path path) throws IOException {
        try (var ch = FileChannel.open(path, READ, NOFOLLOW_LINKS)) { ch.force(true); }
    }
    private static void writeAll(FileChannel ch, byte[] data) throws IOException {
        var buf = ByteBuffer.wrap(data); while (buf.hasRemaining()) ch.write(buf); ch.force(true);
    }
    private void validate(Meta m) throws IOException {
        if(!java.util.Objects.equals(dimensionKey,m.encoding.dimensionKey)) throw new IOException("Lazy job dimension mismatch: expected "+dimension);
        if (!m.index.matches("[0-9a-f]{64}") || !m.policy.matches("[0-9a-f]{64}") || !m.head.matches("[0-9a-f]{64}")
                || (m.area()!=null && m.scope!=m.area().size()) || m.scope < 1 || m.cap < 1 || m.cap > 65536 || m.done < 0 || m.done > m.scope || m.blocks < 0 || m.blocks > (long)m.done * m.cap)
            throw new IOException("Invalid lazy-job metadata");
        if(m.exclusions!=null && (m.area()!=null || m.remaining()<0 || m.active && m.complete()))
            throw new IOException("Invalid lazy-job exclusion budget");
    }
    Meta read() throws IOException {
        try { directory(dir); regular(manifest()); } catch (NoSuchFileException missing) { return null; }
        String raw;
        try (var input = Files.newInputStream(manifest(), READ, NOFOLLOW_LINKS)) {
            byte[] b = input.readNBytes(1025); if (b.length > 1024) throw new IOException("Oversized lazy-job metadata");
            raw = new String(b,StandardCharsets.US_ASCII);
        }
        String[] parts = raw.split("\n", -1);
        if (parts.length != 3 || !parts[2].isEmpty() || !HEX.formatHex(sha().digest(parts[1].getBytes(StandardCharsets.US_ASCII))).equals(parts[0]))
            throw new IOException("Invalid lazy-job manifest checksum");
        String[] p = parts[1].split(" ",-1);
        try {
            LazyExclusionFile.Ref ref=null;
            if(p[p.length-1].startsWith("exclusions=")) {
                String[] fields=p[p.length-1].substring("exclusions=".length()).split(":",-1);
                if(fields.length!=2 || !fields[0].matches("[1-9][0-9]{0,6}")) throw new IOException("Malformed lazy exclusion reference");
                ref=new LazyExclusionFile.Ref(Integer.parseInt(fields[0]),fields[1]);
                p=java.util.Arrays.copyOf(p,p.length-1);
            }
            Encoding encoding=Encoding.parse(p);
            if (!(p[6].equals("active") || p[6].equals("paused"))) throw new IOException("Unknown lazy-job manifest format");
            Meta m = new Meta(UUID.fromString(p[1]),p[2],p[3],Integer.parseInt(p[4]),Integer.parseInt(p[5]),p[6].equals("active"),Integer.parseInt(p[7]),Long.parseLong(p[8]),p[9],encoding,ref);
            validate(m); return m;
        } catch (IllegalArgumentException ex) { throw new IOException("Malformed lazy-job manifest",ex); }
    }
    private static byte[] encode(Meta m) {
        String line = m.encoding.magic+" "+m.id+" "+m.index+" "+m.policy+" "+m.scope+" "+m.cap+" "+(m.active?"active":"paused")+" "+m.done+" "+m.blocks+" "+m.head+m.encoding.suffix()+(m.exclusions==null?"":m.exclusions.field());
        return (HEX.formatHex(sha().digest(line.getBytes(StandardCharsets.US_ASCII)))+"\n"+line+"\n").getBytes(StandardCharsets.US_ASCII);
    }
    static String restartDigest(Meta m) { return GuardLedger.hash(encode(m)); }
    void save(Meta m) throws IOException {
        validate(m); directory(dir);
        byte[] data = encode(m);
        Path tmp = Files.createTempFile(dir,".lazy-meta-",".tmp");
        try {
            try (var ch=FileChannel.open(tmp,WRITE,NOFOLLOW_LINKS)) { writeAll(ch,data); }
            Files.move(tmp,manifest(),ATOMIC_MOVE,REPLACE_EXISTING); sync(dir);
        } finally { Files.deleteIfExists(tmp); }
    }
    Meta create(UUID id,String index,String policy,int scope,int cap) throws IOException {
        return create(id,index,policy,scope,cap,false);
    }
    Meta create(UUID id,String index,String policy,int scope,int cap,boolean ignoreClaims) throws IOException {
        return create(id,index,policy,scope,cap,SiteMode.claimsOnly(ignoreClaims));
    }
    Meta create(UUID id,String index,String policy,int scope,int cap,SiteMode sites) throws IOException {
        return create(id,index,policy,scope,cap,sites,false);
    }
    Meta create(UUID id,String index,String policy,int scope,int cap,SiteMode sites,boolean debug) throws IOException {
        return create(id,index,policy,scope,cap,encoding(sites,debug,null));
    }
    Meta createArea(UUID id, AreaScope area,long seed,String policy,int cap,SiteMode sites,boolean debug) throws IOException {
        return create(id,area.digest(seed,dimension),policy,area.size(),cap,encoding(sites,debug,area));
    }
    private Meta create(UUID id,String index,String policy,int scope,int cap,Encoding encoding) throws IOException {
        Meta m = new Meta(id,index,policy,scope,cap,true,0,0,seed(id,index,policy,scope,cap,encoding),encoding,null); validate(m); directory(dir);
        try (var ch=FileChannel.open(log(id),WRITE,CREATE_NEW,NOFOLLOW_LINKS)) { ch.force(true); }
        sync(dir); sync(dir.getParent()); save(m); generation=LazyPin.stamp(log(id)); pinned=null; return m;
    }
    // A quick read-only probe; only recover() authenticates the progress frames.
    boolean diagnosticProgressLength(Meta m) throws IOException {
        var attributes=Files.readAttributes(log(m.id()),BasicFileAttributes.class,NOFOLLOW_LINKS);
        return attributes.isRegularFile() && attributes.size()==(long)m.done()*FRAME;
    }
    void verify(Meta m) throws IOException {
        Path p=log(m.id); directory(dir);
        var now=LazyPin.stamp(p);
        if (!m.equals(read()) || !now.equals(generation) || (long)now.get("size")!=(long)m.done*FRAME)
            throw new IOException("Lazy manifest or progress log changed; inspect backup");
        verifyExclusions(m);
    }
    LazyExclusionFile.Snapshot exclusions(Meta m) throws IOException {
        if(m.exclusions==null) return LazyExclusionFile.Snapshot.EMPTY;
        if(pinned==null || !pinned.matches(m)) pinned=new Pinned(m.id,m.exclusions,exclusionFile.read(m.id,m.exclusions));
        pinned.snapshot.verify(); return pinned.snapshot;
    }
    private LazyExclusionFile.Snapshot verifyExclusions(Meta m) throws IOException {
        if(m.exclusions==null) return LazyExclusionFile.Snapshot.EMPTY;
        if(pinned==null || !pinned.matches(m)) throw new IOException("Lazy exclusions were not audited");
        pinned.snapshot.verify(); return pinned.snapshot;
    }
    Meta addExclusions(Meta m,LongOpenHashSet added) throws IOException {
        if(m.active || m.area()!=null || m.complete() || added.size()>m.remaining()) throw new IOException("Unexpected lazy exclusion budget or state");
        verify(m);
        if(added.isEmpty()) return m;
        var written=exclusionFile.write(m.id,verifyExclusions(m),added);
        verify(m); written.snapshot().verify(); // commit only over the exact audited base
        var next=m.withExclusions(written.ref());
        save(next); pinned=new Pinned(next.id,next.exclusions,written.snapshot()); return next;
    }
    /** One bounded append per successful commit (including an authoritative zero). */
    Meta append(Meta m,long chunk,int blocks) throws IOException {
        if (!m.withinFrozenArea(chunk) || !m.active || m.complete() || blocks < 0 || blocks > m.cap || verifyExclusions(m).contains(chunk))
            throw new IOException("Unexpected lazy progress/budget or excluded chunk");
        byte[] frame=ByteBuffer.allocate(FRAME).putLong(chunk).putInt(blocks).array();
        var md=sha(); md.update(HEX.parseHex(m.head)); String head=HEX.formatHex(md.digest(frame));
        Meta next = new Meta(m.id,m.index,m.policy,m.scope,m.cap,m.remaining()>1,m.done+1,Math.addExact(m.blocks,blocks),head,m.encoding,m.exclusions);
        Path p=log(m.id); regular(p);
        try(var ch=FileChannel.open(p,WRITE,APPEND,NOFOLLOW_LINKS)) {
            if (ch.size() != (long)m.done*FRAME) throw new IOException("Lazy progress length changed");
            writeAll(ch,frame);
        }
        save(next); generation=LazyPin.stamp(p); return next;
    }
    LongOpenHashSet recover(Meta m, LongPredicate eligible) throws IOException {
        validate(m); Path p=log(m.id); regular(p); var stamp=LazyPin.stamp(p);
        if (Files.size(p)!=(long)m.done*FRAME) throw new IOException("Missing/extra lazy progress records; inspect backup");
        var seen=new LongOpenHashSet(); var md=sha(); byte[] chain=HEX.parseHex(seed(m.id,m.index,m.policy,m.scope,m.cap,m.encoding));
        byte[] frame=new byte[FRAME]; ByteBuffer buf=ByteBuffer.wrap(frame); long total=0;
        try(var in=new DataInputStream(new BufferedInputStream(Files.newInputStream(p,READ,NOFOLLOW_LINKS)))) {
            for(int i=0;i<m.done;i++) {
                in.readFully(frame); buf.rewind(); long key=buf.getLong(); int n=buf.getInt();
                if(n<0 || n>m.cap || !m.withinFrozenArea(key) || !eligible.test(key) || !seen.add(key)) throw new IOException("Invalid or duplicate lazy progress record");
                total=Math.addExact(total,n); md.update(chain); chain=md.digest(frame);
            }
            if(in.read()!=-1 || total!=m.blocks || !HEX.formatHex(chain).equals(m.head)) throw new IOException("Lazy progress does not match manifest");
        }
        // Re-read content at each activation, not just its generation. It is not part of
        // the legacy progress chain; its own digest and membership are audited here.
        pinned=null;
        exclusions(m).validateMembers(eligible,seen::contains);
        if(!stamp.equals(LazyPin.stamp(p)) || !m.equals(read())) throw new IOException("Lazy progress changed during recovery");
        verifyExclusions(m); generation=stamp; return seen;
    }
}
