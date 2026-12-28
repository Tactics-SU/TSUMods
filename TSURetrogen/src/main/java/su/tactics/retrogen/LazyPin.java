package su.tactics.retrogen;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HexFormat;
import java.util.Map;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardOpenOption.READ;

/** The full index and policy are hashed/parsed at approval/activation. For every capture
 * and immediately before commit prove those SAME file generations are present and check
 * the index's content digest trailer. No per-chunk multi-million-key file rehash. Require
 * Unix inode/change-time support: size + mtime alone misses replace/restore edits. On an
 * unsupported filesystem refuse lazy jobs; never weaken the generation check. */
record LazyPin(Path dir, Map<String,Object> index, Map<String,Object> policy, String digest) {
    static Map<String,Object> stamp(Path p) throws IOException {
        Map<String,Object> a=Files.readAttributes(p,"unix:dev,ino,size,lastModifiedTime,ctime,isRegularFile",NOFOLLOW_LINKS);
        if(!Boolean.TRUE.equals(a.get("isRegularFile")) || a.size()!=6) throw new IOException("Cannot pin regular file: "+p);
        return Map.copyOf(a);
    }
    static LazyPin read(Path dir) throws IOException {
        if(!Files.isDirectory(dir,NOFOLLOW_LINKS)) throw new IOException("Not a real policy/index directory");
        Path file=dir.resolve("old-index.bin"); var index=stamp(file); var policy=stamp(dir.resolve("policy.json"));
        ByteBuffer trailer=ByteBuffer.allocate(32);
        try(var ch=FileChannel.open(file,READ,NOFOLLOW_LINKS)) {
            long size=ch.size(); if(size<32) throw new IOException("Truncated historical index");
            ch.position(size-32); while(trailer.hasRemaining()) if(ch.read(trailer)<0) throw new IOException("Index changed during pin");
        }
        return new LazyPin(dir,index,policy,HexFormat.of().formatHex(trailer.array()));
    }
    /** Unix filesystems may timestamp several edits in one clock tick. A digest checked
     * while either file is newly written must not be cached by that stamp alone. Once
     * timestamps have aged, rehash it once off-thread; subsequent edits change ctime
     * even when mtime is restored. Require a local Unix filesystem with <=1s timestamps. */
    boolean mature() {
        long cutoff=System.currentTimeMillis()-2100;
        return ((java.nio.file.attribute.FileTime)index.get("ctime")).toMillis()<cutoff
                && ((java.nio.file.attribute.FileTime)policy.get("ctime")).toMillis()<cutoff;
    }
    void seal(long seed,String approvedPolicy,String dimension) throws IOException {
        if(!mature()) throw new IOException("Index/policy stamps not stable");
        check();
        if(!digest.equals(OldIndex.load(dir.resolve("old-index.bin"),seed,dimension).fingerprint()) ||
                !approvedPolicy.equals(GuardLedger.hash(GuardLedger.read(dir,"policy.json")))) throw new IOException("Approved index/policy digest changed");
        check();
    }
    void check() throws IOException {
        if(!equals(read(dir))) throw new IOException("Approved index or safety policy changed; pause and preview again");
    }
}
