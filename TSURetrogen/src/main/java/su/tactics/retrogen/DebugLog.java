package su.tactics.retrogen;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.nio.file.attribute.*;
import java.util.Arrays;
import java.util.Set;
import java.util.UUID;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardOpenOption.*;

/** One server-thread chunk commit. The rule ledger, not this observational log, controls retries.
 * The private directory and the server world session have one writer. Open all data files
 * relative to pinned directory descriptors. Refuse a provider without these POSIX guarantees. */
final class DebugLog implements AutoCloseable {
    record Target(UUID id, boolean requireExisting) {}
    private static final byte[] HEADER="dimension\tx\ty\tz\told_state\tnew_state\n".getBytes(UTF_8);
    private static final Set<PosixFilePermission> DIR=PosixFilePermissions.fromString("rwx------"), FILE=PosixFilePermissions.fromString("rw-------");
    private final SecureDirectoryStream<Path> dir;
    private final FileChannel channel;
    private final Path name;
    private final String dimension;
    private Path stage;
    private final ByteBuffer buffer=ByteBuffer.allocate(16384);
    private boolean confirmed, failed, published;

    private static SecureDirectoryStream<Path> descend(Path path) throws IOException {
        var root=Files.newDirectoryStream(path.getRoot());
        if (!(root instanceof SecureDirectoryStream<Path> current)) { root.close(); throw new IOException("Debug requires secure directory descriptors"); }
        try {
            for (Path part:path) {
                var next=current.newDirectoryStream(part,NOFOLLOW_LINKS); current.close(); current=next;
            }
            return current;
        } catch (Exception ex) { current.close(); throw ex; }
    }
    private static PosixFileAttributes attrs(SecureDirectoryStream<Path> dir,Path name) throws IOException {
        var view=name==null?dir.getFileAttributeView(PosixFileAttributeView.class):dir.getFileAttributeView(name,PosixFileAttributeView.class,NOFOLLOW_LINKS);
        if(view==null) throw new IOException("Debug requires POSIX attributes");
        return view.readAttributes();
    }
    private static void privateFile(Path absolute,SecureDirectoryStream<Path> dir,Path name,UserPrincipal owner) throws IOException {
        var a=attrs(dir,name);
        if (!a.isRegularFile() || !a.owner().equals(owner) || !a.permissions().equals(FILE)
                || !Integer.valueOf(1).equals(Files.getAttribute(absolute.resolve(name),"unix:nlink",NOFOLLOW_LINKS)))
            throw new IOException("Debug TSV must be an owner-only, single-link regular file");
    }
    static DebugLog open(Path world,Target target) throws IOException {
        return openAt(world.toAbsolutePath().normalize().resolve("tsuretrogen"),target,DimensionScope.OVERWORLD);
    }
    static DebugLog openAt(Path parent,Target target,String dimension) throws IOException {
        Path relative=Path.of("debug"), absolute=parent.resolve(relative);
        var owner=parent.getFileSystem().getUserPrincipalLookupService().lookupPrincipalByName(System.getProperty("user.name"));
        SecureDirectoryStream<Path> dir;
        try(var p=descend(parent)) {
            try { dir=p.newDirectoryStream(relative,NOFOLLOW_LINKS); }
            catch(NoSuchFileException missing) {
                if(target.requireExisting) throw new IOException("Missing prior debug directory",missing);
                // mkdir is the sole path-based creation. The server controls its world directory;
                // no data is opened through this path. Reopen relative to the pinned parent.
                Files.createDirectory(absolute,PosixFilePermissions.asFileAttribute(DIR));
                dir=p.newDirectoryStream(relative,NOFOLLOW_LINKS);
            }
        }
        Path name=Path.of(target.id.toString()+".tsv"), stage=null;
        FileChannel ch=null;
        try {
            var da=attrs(dir,null);
            if (!da.owner().equals(owner) || !da.permissions().equals(DIR)) throw new IOException("Debug directory must be owned by the server and mode 0700");
            boolean existing;
            try { attrs(dir,name); existing=true; } catch(NoSuchFileException absent) { existing=false; }
            if(existing) {
                privateFile(absolute,dir,name,owner);
                ch=(FileChannel)dir.newByteChannel(name,Set.of(READ,WRITE,NOFOLLOW_LINKS));
                long end=ch.size();
                if (end<=HEADER.length || !Arrays.equals(read(ch,0,HEADER.length),HEADER) || read(ch,end-1,1)[0]!='\n')
                    throw new IOException("Incomplete or incompatible prior debug TSV; inspect backup");
                ch.position(end);
            } else {
                if(target.requireExisting) throw new IOException("Missing prior debug TSV; inspect backup");
                Path tmp=Path.of("."+name+"."+UUID.randomUUID()+".tmp");
                ch=(FileChannel)dir.newByteChannel(tmp,Set.of(WRITE,CREATE_NEW,NOFOLLOW_LINKS),PosixFilePermissions.asFileAttribute(FILE)); stage=tmp;
                privateFile(absolute,dir,tmp,owner);
                write(ch,ByteBuffer.wrap(HEADER)); // test writable sink before reservation; NOT published
            }
            return new DebugLog(dir,ch,name,stage,dimension);
        } catch(Exception e) {
            try { if(ch!=null) ch.close(); } finally { try { if(stage!=null) dir.deleteFile(stage); } finally { dir.close(); } }
            throw e;
        }
    }
    private DebugLog(SecureDirectoryStream<Path> dir,FileChannel ch,Path name,Path stage,String dimension) {
        this.dir=dir; channel=ch; this.name=name; this.stage=stage; this.dimension=dimension;
    }
    private static byte[] read(FileChannel ch,long pos,int n) throws IOException {
        ByteBuffer b=ByteBuffer.allocate(n); ch.position(pos);
        while(b.hasRemaining()) if(ch.read(b)<=0) throw new IOException("Short debug TSV"); return b.array();
    }
    private static void write(FileChannel ch,ByteBuffer b) throws IOException {
        while(b.hasRemaining()) if(ch.write(b)<=0) throw new IOException("Short debug write");
    }
    private void flush() throws IOException { buffer.flip(); write(channel,buffer); buffer.clear(); }
    void row(int x,int y,int z,String oldState,String newState) throws IOException {
        confirmed=true;
        try {
            byte[] bytes=(dimension+"\t"+x+"\t"+y+"\t"+z+"\t"+oldState+"\t"+newState+"\n").getBytes(UTF_8);
            if(bytes.length>buffer.remaining()) flush();
            if(bytes.length>buffer.capacity()) write(channel,ByteBuffer.wrap(bytes)); else buffer.put(bytes);
            if(stage!=null) { flush(); dir.move(stage,dir,name); stage=null; published=true; }
        } catch(IOException ex) { failed=true; throw new IOException("Debug TSV write failed after mutation; reservation retained; inspect private log/staging file",ex); }
    }
    @Override public void close() throws IOException {
        try (dir; channel) {
            if(!confirmed && stage!=null) dir.deleteFile(stage);
            if(confirmed && !failed) {
                try {
                    flush(); channel.force(true);
                    if(published) try(var directory=(FileChannel)dir.newByteChannel(Path.of("."),Set.of(READ,NOFOLLOW_LINKS))) { directory.force(true); }
                }
                catch(IOException ex) { throw new IOException("Debug TSV flush failed after mutation; reservation retained; inspect backup",ex); }
            }
        }
    }
}
