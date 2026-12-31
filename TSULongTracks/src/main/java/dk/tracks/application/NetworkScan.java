package dk.tracks.application;

import java.util.Collections;
import java.util.ConcurrentModificationException;
import java.util.Iterator;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Function;

/** Game-thread traversal. Count empty networks and isolated nodes as work too. */
public final class NetworkScan<G, N, E> {
    public enum Status { BUSY, COMPLETE, INVALIDATED }

    private final Iterator<G> graphs;
    private final Function<G, Iterable<N>> nodesOf;
    private final BiFunction<G, N, Iterable<E>> edgesOf;
    private Iterator<N> nodes = Collections.emptyIterator();
    private Iterator<E> edges = Collections.emptyIterator();
    private G graph;
    private N node;

    public NetworkScan(Iterable<G> networks, Function<G, Iterable<N>> nodesOf,
            BiFunction<G, N, Iterable<E>> edgesOf) {
        this.graphs = networks.iterator();
        this.nodesOf = nodesOf;
        this.edgesOf = edgesOf;
    }

    /** Publish the accumulated result only on COMPLETE. Discard this cursor on either terminal status. */
    public Status advance(int budget, BiConsumer<N, E> visit) {
        if (budget < 1) {
            throw new IllegalArgumentException("Expected a positive scan budget");
        }
        for (int step = 0; step < budget; step++) {
            E edge;
            try {
                if (edges.hasNext()) {
                    edge = edges.next();
                } else if (nodes.hasNext()) {
                    node = nodes.next();
                    edges = edgesOf.apply(graph, node).iterator();
                    continue;
                } else if (graphs.hasNext()) {
                    graph = graphs.next();
                    nodes = nodesOf.apply(graph).iterator();
                    continue;
                } else {
                    return Status.COMPLETE;
                }
            } catch (ConcurrentModificationException changedBetweenTicks) {
                // A live network was edited after the previous slice. Never publish a partial traversal.
                return Status.INVALIDATED;
            }
            visit.accept(node, edge);
        }
        return Status.BUSY;
    }
}
