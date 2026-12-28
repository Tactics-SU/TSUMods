package su.tactics.retrogen;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.UUID;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardOpenOption.*;

/** Single-use authorization for one exact paused checkpoint, not a mutation/progress log.
 * Both operations run under the Minecraft world session lock. */
record RestartMarker(String dimension, UUID job, String checkpoint) {
    private static final String FORMAT="tsuretrogen/restart/v1";
    private static final String FILE="lazy-restart.v1";
    private static final int MAX=1024;

    static RestartMarker of(String dimension, LazyStore.Meta m) {
        if (m.active() || m.complete()) throw new IllegalArgumentException("Not an incomplete paused checkpoint");
        return new RestartMarker(dimension,m.id(),LazyStore.restartDigest(m));
    }
    boolean matches(LazyStore.Meta m) {
        return m!=null && !m.active() && !m.complete() && job.equals(m.id()) && checkpoint.equals(LazyStore.restartDigest(m));
    }
    private static Path path(Path root) throws IOException {
        return DimensionScope.checkedDir(root,DimensionScope.OVERWORLD).resolve(FILE);
    }
    void write(Path root) throws IOException {
        Path p=path(root), dir=p.getParent();
        if (Files.exists(p,NOFOLLOW_LINKS)) throw new IOException("Previous restart marker still exists");
        Files.createDirectories(dir);
        // Some worlds only have jobs in non-Overworld dimensions. Sync the parent as well.
        String line=FORMAT+" "+dimension+" "+job+" "+checkpoint;
        byte[] data=(GuardLedger.hash(line.getBytes(StandardCharsets.US_ASCII))+"\n"+line+"\n").getBytes(StandardCharsets.US_ASCII);
        if (data.length>MAX) throw new IOException("Restart marker too large");
        Path tmp=Files.createTempFile(dir,".lazy-restart-",".tmp");
        try {
            try(var ch=FileChannel.open(tmp,WRITE,NOFOLLOW_LINKS)) {
                var bytes=ByteBuffer.wrap(data);
                while(bytes.hasRemaining()) ch.write(bytes);
                ch.force(true);
            }
            try {
                Files.move(tmp,p,ATOMIC_MOVE);
                sync(dir); sync(root);
            } catch (IOException writeFailure) {
                // Do not leave a token to be trusted if we cannot confirm its publication.
                try { if (Files.deleteIfExists(p)) sync(dir); }
                catch (IOException cleanup) { writeFailure.addSuppressed(cleanup); }
                throw writeFailure;
            }
        } finally { Files.deleteIfExists(tmp); }
    }
    static RestartMarker take(Path root) throws IOException {
        Path p=path(root);
        try {
            if(!Files.readAttributes(p,BasicFileAttributes.class,NOFOLLOW_LINKS).isRegularFile())
                throw new IOException("Restart marker is not a regular file");
        } catch (NoSuchFileException absent) { return null; }
        byte[] data;
        try(var in=Files.newInputStream(p,READ,NOFOLLOW_LINKS)) { data=in.readNBytes(MAX+1); }
        // Consume even a malformed regular file. Never activate unless deletion is durable.
        Files.delete(p); sync(p.getParent());
        if(data.length>MAX) throw new IOException("Oversized restart marker");
        String[] lines=new String(data,StandardCharsets.US_ASCII).split("\n",-1);
        if(lines.length!=3 || !lines[2].isEmpty() || !lines[0].equals(GuardLedger.hash(lines[1].getBytes(StandardCharsets.US_ASCII))))
            throw new IOException("Invalid restart marker checksum");
        String[] fields=lines[1].split(" ",-1);
        if(fields.length!=4 || !FORMAT.equals(fields[0]) || !fields[1].matches("[a-z0-9_.-]+:[a-z0-9/._-]+")
                || !fields[2].matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}") || !fields[3].matches("[0-9a-f]{64}"))
            throw new IOException("Invalid restart marker fields");
        return new RestartMarker(fields[1],UUID.fromString(fields[2]),fields[3]);
    }
    private static void sync(Path dir) throws IOException {
        try(var ch=FileChannel.open(dir,READ,NOFOLLOW_LINKS)) { ch.force(true); }
    }
}
