package model.branch;

import java.util.Map;
import java.util.TreeMap;

public final class BranchPredictor {
    private final Map<Integer, Integer> counters = new TreeMap<>();

    public int getState(int pc) { return counters.getOrDefault(pc, 1); }

    public boolean predict(int pc) {
        counters.putIfAbsent(pc, 1);
        return getState(pc) >= 2;
    }

    public void update(int pc, boolean taken) {
        int next = getState(pc) + (taken ? 1 : -1);
        counters.put(pc, Math.clamp(next, 0, 3));
    }

    public Map<Integer, Integer> snapshot() { return Map.copyOf(counters); }
}
