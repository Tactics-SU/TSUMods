package su.tactics.retrogen;

import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.chunk.LevelChunk;

import java.io.IOException;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/** A reviewed coordinate is the operator's attestation of an OLD, safe chunk, including
 * unclaimed builds which cannot reliably be detected automatically. Coordinates in v1
 * are chunk (not block) coordinates. Legacy policy applies only to the Overworld. */
public final class Guard {
    private static final String POLICY = "policy.json";
    private final ServerLevel level;
    private final Path dir;
    private final Policy policy;
    private final GuardClaims claims;
    private final SiteMode sites;
    private final SiteCapabilities capabilities;
    private final List<Block> hosts;

    Guard(ServerLevel level, Path dir, Policy policy, GuardClaims claims, boolean ignoreClaims) {
        this(level,dir,policy,claims,SiteMode.claimsOnly(ignoreClaims));
    }
    Guard(ServerLevel level, Path dir, Policy policy, GuardClaims claims, SiteMode sites) {
        this(level,dir,policy,claims,sites,SiteCapabilities.ALL);
    }
    Guard(ServerLevel level, Path dir, Policy policy, GuardClaims claims, SiteMode sites, SiteCapabilities capabilities) {
        this(level,dir,policy,claims,sites,capabilities,List.of());
    }
    private Guard(ServerLevel level,Path dir,Policy policy,GuardClaims claims,SiteMode sites,SiteCapabilities capabilities,List<Block> hosts) {
        this.level = level;
        this.dir = dir;
        this.policy = policy;
        this.claims = claims;
        this.sites = sites;
        this.capabilities = capabilities;
        this.hosts = hosts;
    }

    public static Guard load(ServerLevel level) throws IOException { return load(level, false); }

    static Guard load(ServerLevel level, boolean ignoreClaims) throws IOException {
        return load(level,SiteMode.claimsOnly(ignoreClaims));
    }
    static Guard load(ServerLevel level, SiteMode sites) throws IOException {
        String dim=DimensionScope.id(level);
        Path dir=DimensionScope.checkedDir(level);
        var capabilities=SiteCapabilities.installed();
        Policy policy;
        try { policy=readPolicy(dir,dim); }
        catch(NoSuchFileException missing) { throw new IOException("Missing policy for "+dim+": "+DimensionScope.relative(dim).resolve(POLICY),missing); }
        var hosts=HostPalette.resolve(policy.hosts(),dim);
        return new Guard(level, dir, policy, !capabilities.claims() || sites.ignoreClaims() ? null : GuardClaims.load(), sites, capabilities,hosts);
    }

    static Policy readPolicy(Path dir,String dim) throws IOException {
        var policy=parse(GuardLedger.read(dir,POLICY));
        verifyDimension(policy,dim);
        return policy;
    }

    static void verifyDimension(Policy policy,String dim) throws IOException {
        if(policy.dimension()==null ? !DimensionScope.OVERWORLD.equals(dim) : !policy.dimension().toString().equals(dim))
            throw new IOException("Policy dimension mismatch: expected "+dim);
    }
    List<Block> hosts() { return hosts; }

    // Same conservative chunk bounds as the command arguments. Never expand an
    // area into individual chunks or multiply its dimensions: even legal areas can be huge.
    static final int COORD_LIMIT = 1_874_999;
    record Area(int xMin, int zMin, int xMax, int zMax) {
        boolean contains(ChunkPos p) { return p.x >= xMin && p.x <= xMax && p.z >= zMin && p.z <= zMax; }
    }
    record Policy(List<ResourceLocation> allow, Set<ChunkPos> reviewed, Set<ChunkPos> excluded,
                  Set<Area> reviewedAreas, Set<Area> excludedAreas, Map<ChunkPos, UUID> claimExceptions, Map<ResourceLocation,OreGroups.Group> groups,
                  ResourceLocation dimension,List<ResourceLocation> hosts,String hash) {
        void verifyCurrent(Path dir) throws IOException {
            if (!hash.equals(GuardLedger.hash(GuardLedger.read(dir, POLICY))))
                throw new IOException("Retrogen policy changed; preview again");
        }
        boolean inScope(ChunkPos chunk) {
            return !excluded.contains(chunk) && excludedAreas.stream().noneMatch(a -> a.contains(chunk))
                    && (reviewed.contains(chunk) || reviewedAreas.stream().anyMatch(a -> a.contains(chunk)));
        }
    }

    static Policy parse(byte[] bytes) throws IOException {
        String text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        Set<String> keys = new HashSet<>();
        Set<ResourceLocation> allow = new LinkedHashSet<>(), hosts=new LinkedHashSet<>();
        ResourceLocation dimension=null;
        Set<ChunkPos> reviewed = new HashSet<>(), excluded = new HashSet<>();
        Set<Area> reviewedAreas = new HashSet<>(), excludedAreas = new HashSet<>();
        Map<ChunkPos, UUID> claimExceptions = new LinkedHashMap<>();
        Map<ResourceLocation,OreGroups.Group> groups = Map.of();
        try (JsonReader json = new JsonReader(new StringReader(text))) {
            json.setLenient(false);
            json.beginObject();
            while (json.hasNext()) {
                String key = json.nextName();
                if (!Set.of("allow", "reviewed", "excluded", "reviewedAreas", "excludedAreas", "claimExceptions", "groups", "dimension", "hosts").contains(key) || !keys.add(key))
                    throw new IOException("Unknown or duplicate policy key: " + key);
                if (key.equals("dimension")) {
                    if(json.peek()!=JsonToken.STRING) throw new IOException("Expected a dimension ID");
                    dimension=explicitId(json.nextString(),"dimension"); continue;
                }
                if (key.equals("groups")) { groups = OreGroups.read(json); continue; }
                if (key.equals("claimExceptions")) {
                    json.beginObject();
                    while (json.hasNext()) {
                        ChunkPos pos = coords(json.nextName());
                        if (json.peek() != JsonToken.STRING) throw new IOException("Expected a team UUID for " + pos);
                        String value = json.nextString();
                        UUID team = UUID.fromString(value);
                        if (!team.toString().equals(value) || (team.getMostSignificantBits() | team.getLeastSignificantBits()) == 0)
                            throw new IOException("Expected canonical non-nil team UUID for " + pos);
                        if (claimExceptions.putIfAbsent(pos, team) != null) throw new IOException("Duplicate claim exception for " + pos);
                    }
                    json.endObject();
                    continue;
                }
                json.beginArray();
                while (json.hasNext()) {
                    if (key.equals("reviewedAreas") || key.equals("excludedAreas")) {
                        Area area = area(json);
                        if (!(key.equals("reviewedAreas") ? reviewedAreas : excludedAreas).add(area))
                            throw new IOException("Duplicate rectangle in " + key + ": " + area);
                        continue;
                    }
                    if (json.peek() != JsonToken.STRING) throw new IOException("Expected a string in " + key);
                    String value = json.nextString();
                    boolean fresh = switch (key) {
                        case "allow" -> allow.add(ruleId(value));
                        case "hosts" -> hosts.add(explicitId(value,"host block"));
                        case "reviewed" -> reviewed.add(coords(value));
                        case "excluded" -> excluded.add(coords(value));
                        default -> throw new AssertionError(key);
                    };
                    if (!fresh) throw new IOException("Duplicate value in " + key + ": " + value);
                }
                json.endArray();
                if(key.equals("hosts") && (hosts.isEmpty() || hosts.size()>HostPalette.LIMIT))
                    throw new IOException("hosts must contain 1 to "+HostPalette.LIMIT+" exact block IDs");
            }
            json.endObject();
            if (json.peek() != JsonToken.END_DOCUMENT || !keys.containsAll(Set.of("allow", "reviewed", "excluded")))
                throw new IOException("Expected allow, reviewed and excluded in policy.json");
        } catch (IllegalStateException | IllegalArgumentException e) {
            throw new IOException("Invalid policy.json: " + e.getMessage(), e);
        }
        for (var e : groups.entrySet()) if (!allow.contains(e.getKey()))
            throw new IOException("Rule not allowed: " + e.getKey() + " in group " + e.getValue().name());
        return new Policy(List.copyOf(allow), Set.copyOf(reviewed), Set.copyOf(excluded),
                Set.copyOf(reviewedAreas), Set.copyOf(excludedAreas), Map.copyOf(claimExceptions), groups,dimension,List.copyOf(hosts),GuardLedger.hash(bytes));
    }

    private static Area area(JsonReader json) throws IOException {
        json.beginArray();
        int[] out = new int[4];
        for (int i = 0; i < out.length; i++) {
            if (json.peek() != JsonToken.NUMBER) throw new IOException("Rectangle requires four integer coordinates");
            out[i] = coordinate(json.nextString());
        }
        json.endArray();
        if (out[0] > out[2] || out[1] > out[3]) throw new IOException("Inverted chunk rectangle");
        return new Area(out[0], out[1], out[2], out[3]);
    }

    private static int coordinate(String value) {
        int n = Integer.parseInt(value);
        if (!Integer.toString(n).equals(value) || n < -COORD_LIMIT || n > COORD_LIMIT)
            throw new IllegalArgumentException("Invalid chunk coordinate: " + value);
        return n;
    }

    static ResourceLocation ruleId(String value) { return explicitId(value,"rule"); }
    private static ResourceLocation explicitId(String value,String kind) {
        ResourceLocation id = ResourceLocation.tryParse(value);
        if (id == null || id.getPath().isEmpty() || !id.toString().equals(value))
            throw new IllegalArgumentException("Expected an explicit namespace:path "+kind+" ID: " + value);
        return id;
    }

    private static ChunkPos coords(String value) {
        int comma = value.indexOf(',');
        if (comma > 0) {
            return new ChunkPos(coordinate(value.substring(0, comma)), coordinate(value.substring(comma + 1)));
        }
        throw new IllegalArgumentException("Expected canonical x,z chunk coordinates: " + value);
    }

    Map<ResourceLocation,OreGroups.Group> groups() { return policy.groups(); }
    public String fingerprint() { return policy.hash(); }
    void verifyCurrent() throws IOException { policy.verifyCurrent(dir); }

    public List<ResourceLocation> select(String optionalRule) {
        if (optionalRule == null) return policy.allow();
        ResourceLocation id = ruleId(optionalRule);
        if (!policy.allow().contains(id)) throw new IllegalArgumentException("Rule not allowed by policy: " + id);
        return List.of(id);
    }

    /** Geometry only. A reviewed rectangle explicitly attests safety throughout its bounds;
     * presence in a disk/chunk index does not constitute review or bypass live checks. */
    public boolean inScope(ChunkPos chunk) { return policy.inScope(chunk); }

    public void check(ChunkPos chunk) throws IOException {
        if (!level.getServer().isSameThread()) throw new IOException("Retrogen checks require the server thread");
        if (!inScope(chunk))
            throw new IOException("Chunk is excluded or not explicitly reviewed: " + chunk);
        LevelChunk loaded = level.getChunkSource().getChunkNow(chunk.x, chunk.z); // no generation, ticket, or wait
        if (loaded == null || !loaded.getFullStatus().isOrAfter(FullChunkStatus.FULL))
            throw new IOException("Reviewed chunk is not fully loaded: " + chunk);
        checkSites(chunk, () -> hasStructures(loaded), () -> hasWaystones(loaded));
    }

    void checkSites(ChunkPos chunk, BooleanSupplier hasStructures, BooleanSupplier hasWaystones) throws IOException {
        if (!sites.ignoreStructures() && hasStructures.getAsBoolean()) throw new IOException("Structure in reviewed chunk: " + chunk);
        if (capabilities.waystones() && !sites.ignoreWaystones() && hasWaystones.getAsBoolean()) throw new IOException("Waystones block in reviewed chunk: " + chunk);
        checkClaim(chunk);
    }

    static boolean hasStructures(LevelChunk loaded) {
        return loaded.hasAnyStructureReferences() || loaded.getAllStarts().values().stream().anyMatch(s -> s.isValid());
    }

    static boolean hasWaystones(LevelChunk loaded) {
        for (var pos : loaded.getBlockEntitiesPos()) {
            if (BuiltInRegistries.BLOCK.getKey(loaded.getBlockState(pos).getBlock()).getNamespace().equals("waystones"))
                return true;
        }
        return false;
    }

    void checkClaim(ChunkPos chunk) throws IOException {
        UUID expected = policy.claimExceptions().get(chunk);
        if (!capabilities.claims()) {
            if (expected != null) throw new IOException("FTB Chunks required to verify team at " + chunk);
            return;
        }
        if (sites.ignoreClaims()) return; // only the FTB lookup/binding; never the live or policy checks
        if (claims != null) claims.check(level, chunk, expected);
        else if (expected != null) throw new IOException("FTB Chunks required to verify team at " + chunk);
    }

    public boolean done(ChunkPos chunk, ResourceLocation rule) {
        try {
            return !state(chunk, rule).equals("pending");
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot verify retrogen ledger", e);
        }
    }

    /** Returns only after every requested pair is marked. A later failure deliberately
     * burns the reservation: never retry an interrupted/partial world mutation. */
    public void reserve(ChunkPos chunk, Collection<ResourceLocation> rules) throws IOException {
        var requested = new LinkedHashMap<ResourceLocation, String>();
        for (var rule : rules) if (requested.put(rule, "reserved") != null) throw new IOException("Duplicate rule: " + rule);
        record(chunk, requested, false);
    }

    Map<ResourceLocation,String> states(ChunkPos chunk) throws IOException { return GuardLedger.states(dir,chunk); }

    public String state(ChunkPos chunk, ResourceLocation rule) throws IOException {
        return GuardLedger.states(dir, chunk).getOrDefault(rule, "pending");
    }

    /** All requested transitions are validated against one current snapshot and committed
     * together. A failed finish must never release the reservation for another attempt. */
    public void record(ChunkPos chunk, Map<ResourceLocation, String> requested, boolean forceExisting) throws IOException {
        Map<ResourceLocation, String> batch = new LinkedHashMap<>(requested);
        if (batch.isEmpty() || !policy.allow().containsAll(batch.keySet())) throw new IOException("No approved transition");
        check(chunk); // current live state, not a preview-time claim/loaded-state cache
        GuardLedger.record(dir, chunk, batch, forceExisting, () -> {
            policy.verifyCurrent(dir);
            checkClaim(chunk); // still on the server thread, just before atomic ledger publication
        });
    }
}
