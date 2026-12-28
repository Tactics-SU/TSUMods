package su.tactics.retrogen;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.Arrays;
import java.util.HexFormat;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

/** Immutable historical membership, not a loaded-chunk or safety check. No world/chunk IO. */
public final class OldIndex {
    private static final byte[] MAGIC = "TSUOLDIX".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] DIMENSION = DimensionScope.OVERWORLD.getBytes(StandardCharsets.US_ASCII);
    private static final int MAX_CHUNKS = 4_000_000;
    private static final int FIXED_BYTES = MAGIC.length + 4 + 1 + 8 + 32 + 4 + 32;
    private static final int MAX_ID_BYTES=32767;
    private static final int CAPTURE_BYTES = Long.BYTES + 1;
    private final long[] keys;
    private final String fingerprint;

    private final String description;

    private OldIndex(long[] keys, byte[] digest, String description) {
        this.description = description;
        this.keys = keys;
        this.fingerprint = HexFormat.of().formatHex(digest);
    }

    public static OldIndex load(ServerLevel level) throws IOException {
        return load(DimensionScope.checkedDir(level).resolve("old-index.bin"),level.getSeed(),DimensionScope.id(level));
    }

    /** Pure worker overloads: the caller captures the file, seed and dimension on the server thread. */
    public static OldIndex load(Path file,long expectedSeed) throws IOException {
        return load(file,expectedSeed,DimensionScope.OVERWORLD);
    }
    static OldIndex load(Path file,long expectedSeed,String expectedDimension) throws IOException {
        byte[] id=expectedDimension.getBytes(StandardCharsets.US_ASCII);
        if(id.length<1 || id.length>MAX_ID_BYTES) throw new IOException("Invalid index dimension ID length");
        Path dir = file.toAbsolutePath().getParent();
        if (dir == null || !Files.isDirectory(dir, NOFOLLOW_LINKS)) throw new IOException("Invalid index directory");
        BasicFileAttributes attr = Files.readAttributes(file, BasicFileAttributes.class, NOFOLLOW_LINKS);
        if (!attr.isRegularFile() || attr.size() < FIXED_BYTES || attr.size() > FIXED_BYTES + CAPTURE_BYTES + 2 + MAX_ID_BYTES + 8L * MAX_CHUNKS)
            throw new IOException("Invalid index file or length");
        MessageDigest sha;
        try {
            sha = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
        // Digest outside the buffered input, so read-ahead does not hash the trailer.
        try (DigestInputStream checked = new DigestInputStream(new BufferedInputStream(Files.newInputStream(file, NOFOLLOW_LINKS)), sha);
             DataInputStream in = new DataInputStream(checked)) {
            if (!Arrays.equals(in.readNBytes(MAGIC.length), MAGIC)) throw new IOException("Not a historical index");
            int version = in.readInt();
            if (version < 1 || version > 3) throw new IOException("Unsupported historical index format");
            int sourceKind = in.readUnsignedByte();
            if (sourceKind != 2 && !(version == 1 && sourceKind == 1)) throw new IOException("Unsupported index provenance");
            int fixed=FIXED_BYTES;
            if(version<3) {
                if(!Arrays.equals(id,DIMENSION) || !Arrays.equals(in.readNBytes(DIMENSION.length),DIMENSION))
                    throw new IOException("Index dimension mismatch (legacy index is Overworld only)");
                fixed+=DIMENSION.length;
            } else {
                if(in.readUnsignedShort()!=id.length || !Arrays.equals(in.readNBytes(id.length),id))
                    throw new IOException("Index dimension mismatch");
                fixed+=2+id.length;
            }
            if(in.readLong()!=expectedSeed) throw new IOException("Index seed mismatch");
            in.readFully(new byte[32]); // Source digest is included in the immutable fingerprint.
            String description;
            if (version == 1) {
                description = "legacy " + (sourceKind == 1 ? "archive" : "copy") + " (no capture date or timing attestation)";
            } else {
                long captured = in.readLong();
                if (captured < 0 || captured > 253402300799L) throw new IOException("Invalid UTC capture date"); // through year 9999
                String timing = switch (in.readUnsignedByte()) {
                    case 1 -> "before-ores (operator attestation)";
                    case 2 -> "current (late; not proof of pre-ore generation)";
                    default -> throw new IOException("Unknown snapshot timing attestation");
                };
                description = "FULL snapshot " + Instant.ofEpochSecond(captured) + ", " + timing;
                fixed += CAPTURE_BYTES;
            }
            int count = in.readInt();
            if (count < 0 || count > MAX_CHUNKS || attr.size() != fixed + count * 8L)
                throw new IOException("Invalid historical index count");
            long[] keys = new long[count];
            for (int i = 0; i < count; i++) {
                keys[i] = in.readLong();
                if (i > 0 && keys[i - 1] >= keys[i]) throw new IOException("Noncanonical historical index");
            }
            byte[] digest = sha.digest();
            checked.on(false);
            if (!MessageDigest.isEqual(digest, in.readNBytes(32)) || in.read() != -1)
                throw new IOException("Historical index integrity failure");
            return new OldIndex(keys, digest, description);
        }
    }

    public boolean contains(ChunkPos pos) { return Arrays.binarySearch(keys, pos.toLong()) >= 0; }
    void forEach(java.util.function.LongConsumer visit) { for(long key:keys) visit.accept(key); }
    public int size() { return keys.length; }
    public String description() { return description; }
    public String fingerprint() { return fingerprint; }

    public int countInScope(Guard guard) {
        int n = 0;
        for (long key : keys) if (guard.inScope(new ChunkPos(key))) n++;
        return n;
    }
}
