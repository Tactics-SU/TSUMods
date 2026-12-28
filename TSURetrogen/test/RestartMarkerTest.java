package su.tactics.retrogen;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.UUID;

public final class RestartMarkerTest {
    private static final String DIM="minecraft:the_nether";
    public static void main(String[] args) throws Exception {
        var root=Files.createTempDirectory("tsu-restart-test");
        try {
            assert RestartMarker.take(root)==null;
            var dir=root.resolve(DimensionScope.relative(DIM));
            Files.createDirectories(dir);
            var store=new LazyStore(dir,DIM);
            var active=store.create(UUID.randomUUID(),"1".repeat(64),"2".repeat(64),2,100,SiteMode.NONE);
            var paused=active.mode(false);
            var marker=RestartMarker.of(DIM,paused);
            assert marker.matches(paused) && !marker.matches(active) && !marker.matches(null);
            var later=store.append(active,42,5).mode(false);
            assert !marker.matches(later);
            assert !marker.matches(store.create(UUID.randomUUID(),"1".repeat(64),"2".repeat(64),2,100,SiteMode.NONE).mode(false));
            marker.write(root);
            expectIOException(()->marker.write(root));
            assert marker.equals(RestartMarker.take(root));
            assert RestartMarker.take(root)==null;
            var path=root.resolve("tsuretrogen/lazy-restart.v1");
            Files.writeString(path,"corrupt\n");
            expectIOException(()->RestartMarker.take(root));
            assert RestartMarker.take(root)==null;
            Files.createSymbolicLink(path,dir.resolve("lazy-job.v1"));
            expectIOException(()->RestartMarker.take(root));
            assert Files.isSymbolicLink(path) && store.read()!=null;
            Files.delete(path);
            assert RestartMarker.take(root)==null;
        } finally {
            try(var paths=Files.walk(root)) {
                for(Path p:paths.sorted(Comparator.reverseOrder()).toList()) Files.delete(p);
            }
        }
        System.out.println("PASS restart marker: exact UUID/progress, atomic single use, corruption and no symlinks");
    }
    @FunctionalInterface private interface Io { void run() throws IOException; }
    private static void expectIOException(Io check) throws IOException {
        try { check.run(); } catch(IOException expected) { return; }
        throw new AssertionError("Expected IOException");
    }
}
