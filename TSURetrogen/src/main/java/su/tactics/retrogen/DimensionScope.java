package su.tactics.retrogen;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.storage.LevelResource;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

/** The legacy directory remains Overworld-only. A digest of the entire resource ID is a
 * single file component: no traversal, path-prefix collisions, or platform name issues. */
final class DimensionScope {
    static final String OVERWORLD="minecraft:overworld";
    static String id(ServerLevel level) { return level.dimension().location().toString(); }
    static String key(String id) { return GuardLedger.hash(id.getBytes(StandardCharsets.US_ASCII)); }
    static Path relative(String id) {
        Path root=Path.of("tsuretrogen");
        return OVERWORLD.equals(id)?root:root.resolve("dimensions").resolve(key(id));
    }
    static Path root(net.minecraft.server.MinecraftServer server) { return server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize(); }
    static Path dir(ServerLevel level) { return root(level.getServer()).resolve(relative(id(level))); }
    static Path checkedDir(ServerLevel level) throws IOException { return checkedDir(root(level.getServer()),id(level)); }
    static Path checkedDir(Path root,String dimension) throws IOException {
        Path path=root;
        for(Path component:relative(dimension)) {
            path=path.resolve(component);
            try {
                if(!Files.readAttributes(path,BasicFileAttributes.class,NOFOLLOW_LINKS).isDirectory())
                    throw new IOException("Retrogen directory is not a real directory: "+path);
            } catch(NoSuchFileException missing) { return root.resolve(relative(dimension)); }
        }
        return path;
    }
    private DimensionScope() {}
}
