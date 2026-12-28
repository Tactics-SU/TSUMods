package su.tactics.tsubiters.waves;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.BufferedWriter;
import java.io.IOException;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReferenceArray;
import java.util.concurrent.locks.LockSupport;
import org.slf4j.LoggerFactory;

/** Bounded single-world-thread producer and one private I/O consumer. No world objects in queued messages. */
final class WaveMetrics {
    enum Mode { OFF, BASIC, FULL }
    enum Phase { BEFORE, ACTIVE, AFTER }
    enum File {
        TICKS("phase,tick,start_delta_ns,server_work_ns,heap_used_bytes,heap_committed_bytes,gc_count,gc_time_ms,players_in_march_dimension"),
        WAVES("tick,wave,event,reason,members,arrived,dead,in_flight,lost,aborted,cleared,first_arrival_tick,last_arrival_tick,leader,stretch_blocks,route_length_blocks"),
        MOBS("tick,wave,uuid,state,x,y,z,health,observed_speed_blocks_per_tick,observed_distance_blocks,route_progress_blocks,cursor,posts,horizontal_collision,stop_episodes,stuck_episodes,chunk_x,chunk_z,note,last_actual_post_tick,leader"),
        NAVIGATION("tick,wave,uuid,kind,result,target_x,target_y,target_z,nanos,nodes,length_blocks,cursor,route_revision"),
        CHUNKS("tick,dimension,event,x,z,owned_count_or_flag,loaded_count_or_flag,entity_ready_count_or_flag,block_chunk_ticks,participant_entity_posts,owner,request_id,request_kind,requested_tick,elapsed_ticks,elapsed_ns,resolution_reason"),
        EVENTS("tick,wave,uuid,event,detail");
        final String header;
        final int columns;
        File(String header) { this.header = header; columns = header.split(",").length; }
        String diskName() { return name().toLowerCase(java.util.Locale.ROOT) + ".csv"; }
    }

    record Sample(long tick, Long deltaNs, long workNs, Long heap, Long committed, Long gcCount, Long gcMs) {}
    record Tick(Phase phase, Sample data) {}

    /** Exact integer count/sum/extrema; means are derived, never averaged across averages. */
    static final class Durations {
        long count, total, min = Long.MAX_VALUE, max;
        void add(long value) {
            count++;
            total += value;
            min = Math.min(min, value);
            max = Math.max(max, value);
        }
        void include(Durations other) {
            if (other.count == 0) return;
            count += other.count;
            total += other.total;
            min = Math.min(min, other.min);
            max = Math.max(max, other.max);
        }
        Double mean() { return count == 0 ? null : (double) total / count; }
        Map<String, Object> summary() {
            var out = new LinkedHashMap<String, Object>();
            out.put("count", count); out.put("total", total); out.put("mean", mean());
            out.put("min", count == 0 ? null : min); out.put("max", count == 0 ? null : max);
            return out;
        }
    }

    static final class ObservedSpeed {
        long samples;
        double distance, min = Double.POSITIVE_INFINITY;
        void add(double step) { samples++; distance += step; min = Math.min(min, step); }
        void include(ObservedSpeed other) {
            samples += other.samples;
            distance += other.distance;
            min = Math.min(min, other.min);
        }
        Double mean() { return samples == 0 ? null : distance / samples; }
        Double minimum() { return samples == 0 ? null : min; }
    }

    static final class Rolling {
        private final ArrayDeque<Sample> recent = new ArrayDeque<>(WaveRules.BASELINE);
        private final Runtime runtime = Runtime.getRuntime();
        private final List<GarbageCollectorMXBean> collectors = ManagementFactory.getGarbageCollectorMXBeans();
        private long previousTick = Long.MIN_VALUE, lastStart;
        private Long delta;
        private long cost;
        private long costBeforePre;

        void pre(long tick) {
            long now = System.nanoTime();
            costBeforePre = cost;
            delta = previousTick == tick - 1 ? now - lastStart : null;
            lastStart = now;
            previousTick = tick;
            cost += System.nanoTime() - now;
        }

        Sample post(long tick, long nativeWorkNs) {
            long start = System.nanoTime();
            Long heap = null, committed = null, gcCount = null, gcMs = null;
            if (tick % 20 == 0) {
                committed = runtime.totalMemory();
                heap = committed - runtime.freeMemory();
                boolean countSupported = !collectors.isEmpty(), timeSupported = !collectors.isEmpty();
                long count = 0, ms = 0;
                for (var c : collectors) {
                    long n = c.getCollectionCount(), elapsed = c.getCollectionTime();
                    if (n < 0) countSupported = false; else count += n;
                    if (elapsed < 0) timeSupported = false; else ms += elapsed;
                }
                gcCount = countSupported ? count : null;
                gcMs = timeSupported ? ms : null;
            }
            var sample = new Sample(tick, previousTick == tick ? delta : null, nativeWorkNs, heap, committed, gcCount, gcMs);
            if (recent.size() == WaveRules.BASELINE) recent.removeFirst();
            recent.addLast(sample);
            cost += System.nanoTime() - start;
            return sample;
        }

        List<Sample> snapshot() { return List.copyOf(recent); }
        long latest() { return recent.isEmpty() ? Long.MIN_VALUE : recent.getLast().tick(); }
        long cost() { return cost; }
        long thisTickCost() { return cost - costBeforePre; }
    }

    enum Kind {
        TICK_SAMPLE, CHUNK, WAVE_SAMPLE, MEMBER_STATE, MEMBER_POST, ROUTE_SNAPSHOT,
        PATH_REQUEST, PATH_SEARCH, PATH_CHECK, PATH_REFUSAL, PATH_ASSIGN, PATH_REUSE, PATH_DROP,
        MEMBER_TRIGGER, GROUP_TRIGGER, GROUP_REQUEST, GROUP_ATTEMPT, GROUP_DECISION, GROUP_EFFECT, GROUP_ROUTE_SELECTION, MEMBER_BREACH, GROUP_BREACH
    }
    record Series(UUID id, String dimension) {}
    record Scope(Integer wave, UUID group, UUID member) {
        static final Scope DIMENSION = new Scope(null, null, null);
    }
    static final Map<String, Object> NOT_OBSERVED = Map.of("state", "not_observed");
    static final Map<String, Object> NOT_APPLICABLE = Map.of("state", "not_applicable");
    static Object observed(Object x) { return x == null ? NOT_OBSERVED : x; }
    static final int EVENT_LIMIT = 240_000;

    private static final Gson JSON = new GsonBuilder().serializeNulls().setPrettyPrinting().create();
    private static final Gson JSON_LINE = new GsonBuilder().serializeNulls().create();
    private static final int BATCH_SIZE = 64, QUEUE_SIZE = 128;
    private static final File[] FILES = File.values();
    private final Mode mode;
    private final Path directory;
    private final Map<String, Object> config;
    private final Series series;
    private final int eventLimit, queueCapacity;
    private final List<Tick> samples = new ArrayList<>();
    private final PacketQueue<List<Entry>> queue;
    private final long[] dropped = new long[FILES.length];
    private List<Entry> batch = new ArrayList<>(BATCH_SIZE);
    private final List<Gap> gaps = new ArrayList<>();
    private final List<Map<String, Object>> catalog = new ArrayList<>();
    private final LinkedHashSet<Long> openRequests = new LinkedHashSet<>();
    private final Map<Kind, Long> droppedEvents = new EnumMap<>(Kind.class), unallocated = new EnumMap<>(Kind.class);
    private Phase eventPhase = Phase.BEFORE;
    private long droppedBatches, droppedTickSamples, producerNs, backgroundRingNs, queuePeak, eventId, eventProducerNs, traceProducerNs;
    private final long startedNs = System.nanoTime();
    private volatile String failure;
    private volatile boolean done;
    private volatile Finish finish;
    private final Thread worker;
    private long ioBatchNs;
    private long rowsWritten, eventsWritten;

    /** Single producer and single consumer; neither locks nor makes the other wait. */
    static final class PacketQueue<T> {
        private final AtomicReferenceArray<T> slots;
        private volatile long written, taken;
        private long peak;
        PacketQueue(int size) { slots = new AtomicReferenceArray<>(size); }
        boolean offer(T value) {
            long p = written;
            long pending = p - taken;
            if (pending >= slots.length()) return false;
            peak = Math.max(peak, pending + 1);
            slots.set((int) (p % slots.length()), value);
            written = p + 1;
            return true;
        }
        T poll() {
            long c = taken;
            if (c == written) return null;
            T packet = slots.getAndSet((int) (c % slots.length()), null);
            taken = c + 1;
            return packet;
        }
        long size() { return written - taken; }
    }

    private sealed interface Entry permits Row, Event {}
    private record Row(File file, Object[] fields) implements Entry {}
    private record Event(long event_id, long tick, Phase phase, String dimension, Integer wave,
                         UUID group_id, UUID entity_uuid, Kind kind, List<Long> cause_ids, Map<String, Object> data) implements Entry {}
    private record Gap(long first, long last, Kind kind) {}
    private record Finish(List<Tick> ticks, Map<String, Object> gameplay, Map<String, Long> dropped, long droppedBatches,
                          long droppedTickSamples, long producerNs, long backgroundRingNs, long queuePeak,
                          long lastEventId, List<Gap> gaps, List<Map<String, Object>> catalog, List<Long> openRequests,
                          Map<Kind, Long> droppedEvents, Map<Kind, Long> unallocated, long eventProducerNs,
                          long traceProducerNs, long captureWallNs) {}

    // Keep the A02 fixture runnable without changing its schema or the C06 inputs.
    WaveMetrics(Mode mode, Path directory, Map<String, Object> config) {
        this(mode, directory, config, null);
    }

    WaveMetrics(Mode mode, Path directory, Map<String, Object> config, Series series) {
        this(mode, directory, config, series, QUEUE_SIZE, EVENT_LIMIT, () -> {});
    }

    WaveMetrics(Mode mode, Path directory, Map<String, Object> config, Series series, int queueSize, int eventLimit, Runnable beforeDrain) {
        this.mode = mode;
        this.directory = directory;
        this.config = Map.copyOf(config);
        this.series = series;
        this.eventLimit = eventLimit;
        queueCapacity = queueSize;
        queue = new PacketQueue<>(queueSize);
        if (mode == Mode.OFF) {
            worker = null;
            done = true;
        } else {
            worker = new Thread(() -> write(beforeDrain), "tsubiters-waves-io");
            worker.setDaemon(true);
            worker.start();
        }
    }

    boolean full() { return mode == Mode.FULL; }
    boolean enabled() { return mode != Mode.OFF; }
    boolean done() { return done; }
    boolean closing() { return finish != null; }
    long lostRows() { return Arrays.stream(dropped).sum(); }
    String sinkStatus() {
        if (!enabled()) return "OFF";
        if (failure != null) return "ERROR " + failure;
        return (done ? "complete" : "queued batches=" + queue.size()) + ", dropped rows=" + lostRows()
                + ", dropped v3 events=" + droppedEvents.values().stream().mapToLong(Long::longValue).sum()
                + ", beyond v3 limit=" + unallocated.values().stream().mapToLong(Long::longValue).sum();
    }

    void row(File file, Object... fields) {
        if (!enabled() || closing()) return;
        long start = System.nanoTime();
        if (fields.length != file.columns) throw new IllegalArgumentException("bad metrics row for " + file);
        if (failure != null) dropped[file.ordinal()]++;
        else add(new Row(file, fields));
        if (series != null && file == File.CHUNKS) chunkEvent(fields);
        producerNs += System.nanoTime() - start;
    }

    private void add(Entry entry) {
        batch.add(entry);
        if (batch.size() == BATCH_SIZE) flush();
    }

    void activate() { eventPhase = Phase.ACTIVE; }
    void waveAllocated(int number) {
        if (enabled() && series != null) catalog.add(Map.of("wave", number, "dimension", series.dimension()));
    }

    boolean recordingEvents() { return enabled() && series != null && !closing() && failure == null && eventId < eventLimit; }
    void countAtLimit(Kind kind) {
        if (enabled() && series != null && !closing() && eventId >= eventLimit) unallocated.merge(kind, 1L, Long::sum);
    }
    void chargeTrace(long ns) { traceProducerNs += ns; }

    // Payload owns immutable JSON values only. Allocation and loss marking are producer-side.
    long event(long tick, Scope scope, Kind kind, List<Long> causes, Map<String, Object> data) {
        return event(tick, scope, kind, causes, data, false);
    }

    long search(long tick, Scope scope, List<Long> causes, Map<String, Object> data, boolean hasPath) {
        return event(tick, scope, Kind.PATH_SEARCH, causes, data, hasPath);
    }

    private long event(long tick, Scope scope, Kind kind, List<Long> causes, Map<String, Object> data, boolean hasPath) {
        if (!enabled() || series == null || closing() || failure != null) return 0;
        long start = System.nanoTime();
        if (terminalRequest(kind, data)) openRequests.remove(data.get("request_id"));
        if (eventId >= eventLimit) {
            unallocated.merge(kind, 1L, Long::sum);
            return 0;
        }
        long id = ++eventId;
        if (opensRequest(kind)) openRequests.add(id);
        if (hasPath) {
            data = new LinkedHashMap<>(data);
            data.put("path_id", id);
        }
        add(new Event(id, tick, eventPhase, series.dimension(), scope.wave(), scope.group(), scope.member(), kind, List.copyOf(causes), Map.copyOf(data)));
        eventProducerNs += System.nanoTime() - start;
        return id;
    }

    private static boolean opensRequest(Kind kind) {
        return kind == Kind.PATH_REQUEST || kind == Kind.GROUP_REQUEST;
    }

    private static boolean terminalRequest(Kind kind, Map<String, Object> data) {
        return kind == Kind.PATH_ASSIGN || kind == Kind.PATH_REFUSAL
                || kind == Kind.GROUP_DECISION && !"DEFERRED".equals(data.get("status"));
    }

    private void chunkEvent(Object[] f) {
        if (!recordingEvents()) {
            countAtLimit(Kind.CHUNK);
            return;
        }
        var data = new LinkedHashMap<String, Object>();
        data.put("event", f[2].toString());
        data.put("chunk", f[3] == null ? NOT_APPLICABLE : List.of(f[3], f[4]));
        data.put("owned", observed(f[5])); data.put("loaded", observed(f[6])); data.put("entity_ready", observed(f[7]));
        data.put("block_chunk_ticks", observed(f[8])); data.put("participant_entity_posts", observed(f[9]));
        if (f[11] != null) {
            data.put("chunk_request_id", f[11]); data.put("request_kind", f[12]); data.put("requested_tick", f[13]);
            data.put("elapsed_ticks", observed(f[14])); data.put("elapsed_ns", observed(f[15])); data.put("resolution_reason", observed(f[16]));
        }
        event((long) f[0], Scope.DIMENSION, Kind.CHUNK, List.of(), data);
    }

    void chunkRequest(String dimension, UUID owner, ChunkReadiness.Update update) {
        var req = update.request();
        Boolean ready = update.event() == ChunkReadiness.Event.REQUEST_READY ? Boolean.TRUE : null;
        row(File.CHUNKS, update.tick(), dimension, update.event(), req.chunk().x(), req.chunk().z(), ready, ready, ready,
                null, null, owner, req.id(), req.kind(), req.tick(), update.elapsedTicks(), update.elapsedNs(), update.reason());
    }

    void tick(Phase phase, Sample sample, long ringCost, Integer playersInDimension) {
        if (!enabled() || closing()) return;
        long start = System.nanoTime();
        if (samples.size() < WaveRules.MAX_TICKS) samples.add(new Tick(phase, sample));
        else droppedTickSamples++;
        backgroundRingNs += ringCost;
        producerNs += System.nanoTime() - start;
        row(File.TICKS, phase, sample.tick(), sample.deltaNs(), sample.workNs(), sample.heap(), sample.committed(), sample.gcCount(), sample.gcMs(), playersInDimension);
        eventPhase = phase;
        if (series != null) event(sample.tick(), Scope.DIMENSION, Kind.TICK_SAMPLE, List.of(), Map.of(
                "start_delta_ns", observed(sample.deltaNs()), "server_work_ns", sample.workNs(),
                "heap_used_bytes", observed(sample.heap()), "heap_committed_bytes", observed(sample.committed()),
                "gc_count", observed(sample.gcCount()), "gc_time_ms", observed(sample.gcMs()),
                "players_in_march_dimension", observed(playersInDimension)));
    }

    void charge(long ns) { if (enabled() && !closing()) producerNs += ns; }

    void flush() {
        if (!enabled() || batch.isEmpty()) return;
        long start = System.nanoTime();
        if (failure != null || !queue.offer(batch)) {
            droppedBatches++;
            for (Entry entry : batch) {
                if (entry instanceof Row row) dropped[row.file().ordinal()]++;
                else lose((Event) entry);
            }
            batch.clear();
        } else {
            queuePeak = Math.max(queuePeak, queue.peak);
            batch = new ArrayList<>(BATCH_SIZE);
            LockSupport.unpark(worker);
        }
        producerNs += System.nanoTime() - start;
    }

    private void lose(Event event) {
        droppedEvents.merge(event.kind(), 1L, Long::sum);
        Gap previous = gaps.isEmpty() ? null : gaps.getLast();
        if (previous != null && previous.last() + 1 == event.event_id() && previous.kind() == event.kind())
            gaps.set(gaps.size() - 1, new Gap(previous.first(), event.event_id(), previous.kind()));
        else gaps.add(new Gap(event.event_id(), event.event_id(), event.kind()));
    }

    void finish(Map<String, Object> gameplay) {
        if (!enabled() || closing()) return;
        flush();
        Map<String, Long> losses = new LinkedHashMap<>();
        for (File file : FILES) losses.put(file.diskName(), dropped[file.ordinal()]);
        finish = new Finish(List.copyOf(samples), Map.copyOf(gameplay), losses, droppedBatches,
                droppedTickSamples, producerNs, backgroundRingNs, queuePeak, eventId, List.copyOf(gaps), List.copyOf(catalog),
                List.copyOf(openRequests), Map.copyOf(droppedEvents), Map.copyOf(unallocated), eventProducerNs, traceProducerNs,
                System.nanoTime() - startedNs);
        LockSupport.unpark(worker);
    }

    void awaitAtShutdown() {
        if (worker == null || done) return;
        try { worker.join(1500); }
        catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
        if (!done) LoggerFactory.getLogger("tsubiters.waves").warn("Wave metrics not flushed within shutdown budget: {}", directory);
    }

    private void write(Runnable beforeDrain) {
        try {
            beforeDrain.run();
            Files.createDirectories(directory.getParent());
            Files.createDirectory(directory);
            if (series == null) json("config.json", config);
            var writtenOpen = new LinkedHashSet<Long>();
            var writers = new BufferedWriter[FILES.length + 1];
            try {
                var events = series == null ? null : writer("events.jsonl");
                writers[FILES.length] = events;
                for (File file : FILES) {
                    var out = writer(file.diskName());
                    writers[file.ordinal()] = out;
                    out.write(file.header);
                    out.newLine();
                }
                while (true) {
                    Finish ending = finish; // observe final publication before polling the last packet.
                    var packet = queue.poll();
                    if (packet == null) {
                        if (ending != null) break;
                        LockSupport.parkNanos(20_000_000L);
                        continue;
                    }
                    long start = System.nanoTime();
                    for (var entry : packet) {
                        if (entry instanceof Row row) {
                            csv(writers[row.file().ordinal()], row.fields());
                            rowsWritten++;
                        } else {
                            var event = (Event) entry;
                            events.write(JSON_LINE.toJson(event));
                            events.write('\n');
                            eventsWritten++;
                            if (opensRequest(event.kind())) writtenOpen.add(event.event_id());
                            if (terminalRequest(event.kind(), event.data())) writtenOpen.remove(event.data().get("request_id"));
                        }
                    }
                    ioBatchNs += System.nanoTime() - start;
                }
            } finally {
                long close = System.nanoTime();
                IOException error = null;
                for (var out : writers) if (out != null) try { out.close(); }
                    catch (IOException e) { if (error == null) error = e; else error.addSuppressed(e); }
                ioBatchNs += System.nanoTime() - close;
                if (error != null) throw error;
            }
            var last = finish;
            var summary = new LinkedHashMap<String, Object>(last.gameplay());
            if (series != null) {
                var v3Config = new LinkedHashMap<String, Object>(config);
                v3Config.put("schema", 3); v3Config.put("series_id", series.id()); v3Config.put("waves", last.catalog());
                v3Config.put("eventLimit", eventLimit);
                json("config.json", v3Config);
                summary.put("schema", 3); summary.put("series_id", series.id()); summary.put("last_event_id", last.lastEventId());
                summary.put("dropped", last.gaps());
                summary.put("open_request_ids", last.openRequests().stream().filter(writtenOpen::contains).toList());
            }
            for (Phase phase : Phase.values()) summary.put(phase.name(), statistics(last.ticks().stream()
                    .filter(t -> t.phase() == phase).map(Tick::data).toList()));
            summary.put("sink", Map.of("rowsWritten", rowsWritten, "droppedRows", last.dropped(), "droppedBatches", last.droppedBatches(),
                    "droppedTickSamplesInMemory", last.droppedTickSamples(), "producerMeasuredNs", last.producerNs(),
                    "ringMeasuredNsInActiveAndAfter", last.backgroundRingNs(), "writerCsvAndCloseWallNs", ioBatchNs));
            if (series != null) {
                long bytes = Files.size(directory.resolve("events.jsonl"));
                summary.put("eventSink", Map.ofEntries(Map.entry("eventsWritten", eventsWritten), Map.entry("droppedByKind", last.droppedEvents()),
                        Map.entry("unallocatedByKind", last.unallocated()), Map.entry("queuePeakPackets", last.queuePeak()),
                        Map.entry("queueCapacityPackets", queueCapacity), Map.entry("packetEntries", BATCH_SIZE), Map.entry("coalescedEvents", 0),
                        Map.entry("eventProducerNs", last.eventProducerNs()), Map.entry("detailSnapshotNs", last.traceProducerNs()),
                        Map.entry("captureWallNs", last.captureWallNs()), Map.entry("eventBytes", bytes),
                        Map.entry("eventBytesPerCaptureSecond", bytes * 1.0e9 / Math.max(1, last.captureWallNs()))));
            }
            // The archive watcher uses summary.json as the completion marker. Publish only after close.
            String pending = "summary.json.tmp";
            json(pending, summary);
            Files.move(directory.resolve(pending), directory.resolve("summary.json"), StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException | RuntimeException e) {
            failure = e.getClass().getSimpleName();
            LoggerFactory.getLogger("tsubiters.waves").error("Wave metrics failed in {} (summary not published)", directory, e);
        } finally {
            done = true;
        }
    }

    private BufferedWriter writer(String name) throws IOException {
        return Files.newBufferedWriter(directory.resolve(name), StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
    }

    private void json(String name, Object data) throws IOException {
        try (var out = writer(name)) { JSON.toJson(data, out); out.newLine(); }
    }

    private static void csv(BufferedWriter out, Object[] fields) throws IOException {
        for (int i = 0; i < fields.length; i++) {
            if (i > 0) out.write(',');
            if (fields[i] == null) continue;
            String value = fields[i].toString();
            if (value.indexOf(',') >= 0 || value.indexOf('"') >= 0 || value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0) {
                out.write('"'); out.write(value.replace("\"", "\"\"")); out.write('"');
            } else out.write(value);
        }
        out.newLine();
    }

    static Map<String, Object> statistics(List<Sample> items) {
        var result = new LinkedHashMap<String, Object>();
        int n = items.size();
        result.put("count", n);
        result.put("firstTick", n == 0 ? null : items.getFirst().tick());
        result.put("lastTick", n == 0 ? null : items.getLast().tick());
        long delta = 0, intervals = 0;
        var durations = new long[n];
        Long firstGc = null, lastGc = null, firstGcMs = null, lastGcMs = null, peakHeap = null, lastCommitted = null;
        int gcSamples = 0, gcMsSamples = 0, heapSamples = 0;
        for (int i = 0; i < n; i++) {
            var s = items.get(i);
            durations[i] = s.workNs();
            if (i > 0 && s.deltaNs() != null && s.tick() - items.get(i - 1).tick() == 1) { delta += s.deltaNs(); intervals++; }
            if (s.heap() != null) { peakHeap = peakHeap == null ? s.heap() : Math.max(peakHeap, s.heap()); lastCommitted = s.committed(); heapSamples++; }
            if (s.gcCount() != null) { if (firstGc == null) firstGc = s.gcCount(); lastGc = s.gcCount(); gcSamples++; }
            if (s.gcMs() != null) { if (firstGcMs == null) firstGcMs = s.gcMs(); lastGcMs = s.gcMs(); gcMsSamples++; }
        }
        Arrays.sort(durations);
        result.put("tps", delta == 0 ? null : 1_000_000_000.0 * intervals / delta);
        result.put("adjacentStartIntervals", intervals);
        result.put("workMeanNs", n == 0 ? null : Arrays.stream(durations).average().orElseThrow());
        result.put("p50Ns", percentile(durations, .50));
        result.put("p95Ns", percentile(durations, .95));
        result.put("p99Ns", percentile(durations, .99));
        result.put("maxNs", n == 0 ? null : durations[n - 1]);
        for (int ms : new int[]{50, 100, 200}) result.put("ticksGe" + ms + "ms", n == 0 ? null :
                Arrays.stream(durations).filter(x -> x >= ms * 1_000_000L).count());
        result.put("heapSamples", heapSamples);
        result.put("peakSampledHeapBytes", peakHeap);
        result.put("lastSampledHeapCommittedBytes", lastCommitted);
        result.put("gcCountSamples", gcSamples);
        result.put("gcTimeSamples", gcMsSamples);
        result.put("gcDeltaCount", gcSamples < 2 || lastGc < firstGc ? null : lastGc - firstGc);
        result.put("gcDeltaMs", gcMsSamples < 2 || lastGcMs < firstGcMs ? null : lastGcMs - firstGcMs);
        return result;
    }

    private static Long percentile(long[] ascending, double quantile) {
        return ascending.length == 0 ? null : ascending[(int) Math.ceil(ascending.length * quantile) - 1];
    }
}
