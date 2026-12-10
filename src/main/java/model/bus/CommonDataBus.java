package model.bus;

import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.PriorityQueue;
import java.util.Set;

public final class CommonDataBus {
    @FunctionalInterface
    public interface Listener { void acceptResult(BroadcastResult result); }

    private final Set<Listener> listeners = new LinkedHashSet<>();
    private final PriorityQueue<BroadcastResult> pending = new PriorityQueue<>(
            Comparator.comparingLong(result -> result.tag().instructionId()));
    private final Set<ProducerTag> queued = new LinkedHashSet<>();
    private BroadcastResult current;

    public void subscribe(Listener listener) { listeners.add(listener); }

    public void request(BroadcastResult result) {
        if (queued.add(result.tag())) {
            pending.add(result);
        }
    }

    public BroadcastResult select() { return pending.peek(); }

    public void publish(BroadcastResult winner) {
        current = winner;
        if (winner != null) {
            pending.remove(winner);
            queued.remove(winner.tag());
            listeners.forEach(listener -> listener.acceptResult(winner));
        }
    }

    public boolean hasPending() { return !pending.isEmpty(); }
    public BroadcastResult current() { return current; }
}
