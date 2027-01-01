package su.tactics.tsuauth;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.GeneralSecurityException;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;
import java.util.function.Predicate;

/** Persist a complete new snapshot before publishing it in memory. Requests never survive a restart. */
public final class Registry {
    public enum Decision { ADMITTED, REJECTED, PENDING }
    public record Result(Decision decision, String requestId) {}
    private static final Result YES = new Result(Decision.ADMITTED, null), NO = new Result(Decision.REJECTED, null);
    private record Request(String name, String pub, long created) {}
    static final int PER_NAME = 4, TOTAL = 128;
    static final long TTL = TimeUnit.MINUTES.toNanos(10);
    private final Map<String,Request> pending = new HashMap<>();
    private final LongSupplier clock;
    public final ServerMode mode;
    private final Path file; private Map<String,String> rows; private final Map<String,Long> generations = new HashMap<>();

    public Registry(Path world) throws IOException,GeneralSecurityException { this(world, ServerMode.AUTOMATIC); }
    public Registry(Path world, ServerMode mode) throws IOException,GeneralSecurityException { this(world, mode, System::nanoTime); }
    /** Clock supplies monotonic nanoseconds, independent of wall-clock adjustments. */
    public Registry(Path world, ServerMode mode, LongSupplier clock) throws IOException,GeneralSecurityException {
        this.mode = Objects.requireNonNull(mode); this.clock = Objects.requireNonNull(clock);
        Path dir=world.resolve("tsuauth");file=dir.resolve("bindings-v1.tsv");
        if(Files.notExists(dir)){Files.createDirectory(dir);save(Map.of());}
        var records=Files.readAllLines(file,StandardCharsets.US_ASCII);if(records.isEmpty() || !records.get(0).equals("TSUAUTH-1"))throw new IOException("invalid auth registry");
        rows=new TreeMap<>();for(String row:records.subList(1,records.size())){String[] kv=row.split("\t",-1);if(kv.length!=2||!Proof.validName(kv[0])||rows.putIfAbsent(kv[0],kv[1])!=null)throw new IOException("invalid auth record");Proof.decode(Base64.getDecoder().decode(kv[1]));}
    }
    private void save(Map<String,String> records)throws IOException {StringBuilder s=new StringBuilder("TSUAUTH-1\n");records.forEach((k,v)->s.append(k).append('\t').append(v).append('\n'));FilesSafe.put(file,s.toString().getBytes(StandardCharsets.US_ASCII));}
    private void bind(String name, String pub) throws IOException {
        var next = new TreeMap<>(rows); next.put(name, pub); save(next); rows = next;
        pending.values().removeIf(r -> r.name.equals(name));
    }
    private void expire(long now) { pending.values().removeIf(r -> now - r.created >= TTL); }
    public synchronized long generation(String name){return generations.getOrDefault(name,0L);}
    public synchronized boolean bound(String name) { return rows.containsKey(name); }
    public synchronized int bindingCount() { return rows.size(); }
    public synchronized int pendingCount(String name) {
        expire(clock.getAsLong());
        return name == null ? pending.size() : (int) pending.values().stream().filter(r -> r.name.equals(name)).count();
    }
    public boolean accept(String name,byte[] challenge,byte[] response,long gen) throws IOException,GeneralSecurityException {
        return check(name,challenge,response,gen).decision == Decision.ADMITTED;
    }
    public synchronized Result check(String name,byte[] challenge,byte[] response,long gen) throws IOException,GeneralSecurityException {
        if(gen != generation(name)) return NO;
        return verified(name, Proof.verify(name,challenge,response));
    }
    public synchronized Result checkV2(String name,byte[] challenge,byte[] response,long gen) throws IOException,GeneralSecurityException {
        if (!Proof.validName(name) || gen != generation(name) || challenge.length != 32) return NO;
        return verified(name, Proof.verifyV2(challenge,response));
    }
    private Result verified(String name, byte[] publicKey) throws IOException {
        String pub = Base64.getEncoder().encodeToString(publicKey);
        String known = rows.get(name);
        if (known != null) return known.equals(pub) ? YES : NO;
        if (mode == ServerMode.AUTOMATIC) { bind(name,pub); return YES; }
        long now = clock.getAsLong(); expire(now);
        int sameName = 0;
        for (var entry : pending.entrySet()) {
            var request = entry.getValue();
            if (!name.equals(request.name)) continue;
            if (pub.equals(request.pub)) return new Result(Decision.PENDING, entry.getKey()); // no TTL extension
            sameName++;
        }
        if (sameName >= PER_NAME || pending.size() >= TOTAL) return NO; // never evict another request
        String id;
        do { id = UUID.randomUUID().toString(); } while (pending.containsKey(id));
        pending.put(id, new Request(name, pub, now));
        return new Result(Decision.PENDING, id);
    }
    public synchronized boolean approve(String name, String id, Predicate<String> whitelisted) throws IOException {
        expire(clock.getAsLong());
        var request = pending.get(id);
        if (mode != ServerMode.APPROVAL || request == null || !request.name.equals(name) || rows.containsKey(name) || !whitelisted.test(name)) return false;
        bind(name, request.pub); return true;
    }
    public synchronized boolean reset(String exactName)throws IOException {
        Map<String,String> next=new TreeMap<>(rows);boolean existed=next.remove(exactName)!=null;save(next);rows=next;generations.merge(exactName,1L,Long::sum);
        expire(clock.getAsLong());
        return pending.values().removeIf(r -> r.name.equals(exactName)) || existed;
    }
}
