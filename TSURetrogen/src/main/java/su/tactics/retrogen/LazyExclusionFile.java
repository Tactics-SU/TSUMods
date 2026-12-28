package su.tactics.retrogen;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;
import java.util.function.LongPredicate;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardOpenOption.*;

/** Immutable job-private blobs. Only the atomic manifest selects a blob. An interrupted
 * apply can leave an unreferenced blob, but cannot leave a manifest pointing at half a set. */
final class LazyExclusionFile {
    private static final int MAX_CHUNKS=4_000_000; // historical index bound
    record Ref(int count,String digest) {
        Ref {
            if(count<1 || count>MAX_CHUNKS || !digest.matches("[0-9a-f]{64}"))
                throw new IllegalArgumentException("Invalid lazy exclusion reference");
        }
        String field() { return " exclusions="+count+":"+digest; }
    }
    static final class Snapshot {
        static final Snapshot EMPTY=new Snapshot(null,Map.of(),new long[0]);
        private final Path path;
        private final Map<String,Object> stamp;
        private final long[] keys;
        Snapshot(Path path,Map<String,Object> stamp,long[] keys) { this.path=path; this.stamp=stamp; this.keys=keys; }
        boolean contains(long key) { return Arrays.binarySearch(keys,key)>=0; }
        void validateMembers(LongPredicate eligible,LongPredicate done) throws IOException {
            for(long key:keys) if(!eligible.test(key) || done.test(key)) throw new IOException("Invalid lazy exclusion: outside approved scope or already done");
        }
        int size() { return keys.length; }
        void verify() throws IOException {
            if(path!=null && !stamp.equals(LazyPin.stamp(path))) throw new IOException("Lazy exclusion file changed; inspect backup: "+path);
        }
    }
    private final Path dir;
    private final String dimension;
    LazyExclusionFile(Path dir,String dimension) { this.dir=dir; this.dimension=dimension; }
    private Path path(UUID id,Ref ref) { return dir.resolve("lazy-"+id+".excluded-"+ref.digest()+".v1"); }
    private String digest(UUID id,byte[] body) {
        try {
            var sha=MessageDigest.getInstance("SHA-256");
            sha.update(("tsuretrogen/lazy-exclusions/v1 "+dimension+" "+id+"\n").getBytes(StandardCharsets.US_ASCII));
            return HexFormat.of().formatHex(sha.digest(body));
        } catch(NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
    }
    Snapshot read(UUID id,Ref ref) throws IOException {
        if(ref==null) return Snapshot.EMPTY;
        Path p=path(id,ref); var stamp=LazyPin.stamp(p);
        int size=ref.count()*Long.BYTES;
        if((long)stamp.get("size")!=size) throw new IOException("Wrong lazy exclusion file length: "+p);
        byte[] body;
        try(var in=Files.newInputStream(p,READ,NOFOLLOW_LINKS)) { body=in.readNBytes(size+1); }
        if(body.length!=size || !ref.digest().equals(digest(id,body))) throw new IOException("Invalid lazy exclusion checksum: "+p);
        long[] keys=new long[ref.count()]; var buf=ByteBuffer.wrap(body);
        for(int i=0;i<keys.length;i++) {
            keys[i]=buf.getLong();
            if(i>0 && keys[i]<=keys[i-1]) throw new IOException("Noncanonical lazy exclusions: "+p);
        }
        var snapshot=new Snapshot(p,stamp,keys); snapshot.verify(); return snapshot;
    }
    record Written(Ref ref,Snapshot snapshot) {}
    Written write(UUID id,Snapshot previous,LongOpenHashSet added) throws IOException {
        long[] keys=Arrays.copyOf(previous.keys,Math.addExact(previous.size(),added.size()));
        if(keys.length==0 || keys.length>MAX_CHUNKS) throw new IOException("Invalid lazy exclusion count");
        int offset=previous.size();
        for(var it=added.iterator();it.hasNext();) keys[offset++]=it.nextLong();
        Arrays.sort(keys);
        var buf=ByteBuffer.allocate(keys.length*Long.BYTES);
        for(int i=0;i<keys.length;i++) {
            if(i>0 && keys[i]<=keys[i-1]) throw new IOException("Cannot add a duplicate lazy exclusion");
            buf.putLong(keys[i]);
        }
        Ref ref=new Ref(keys.length,digest(id,buf.array())); Path p=path(id,ref);
        Snapshot result;
        try { result=read(id,ref); } // a previous interrupted apply may have published this exact blob
        catch(NoSuchFileException absent) {
            Path tmp=Files.createTempFile(dir,".lazy-excluded-",".tmp");
            try {
                try(var ch=FileChannel.open(tmp,WRITE,NOFOLLOW_LINKS)) {
                    buf.flip(); while(buf.hasRemaining()) ch.write(buf); ch.force(true);
                }
                Files.move(tmp,p,ATOMIC_MOVE);
                result=read(id,ref);
            } finally { Files.deleteIfExists(tmp); }
        }
        try(var ch=FileChannel.open(dir,READ,NOFOLLOW_LINKS)) { ch.force(true); }
        return new Written(ref,result);
    }
}
