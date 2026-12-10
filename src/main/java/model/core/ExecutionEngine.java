package model.core;

import java.util.List;
import model.bus.BroadcastResult;

interface ExecutionEngine {
    void tick();
    boolean isDrained();
    BranchContext branch();

    default List<SimulationSnapshot.StationView> stations() { return List.of(); }
    default List<SimulationSnapshot.PipelineView> pipeline() { return List.of(); }
    default BroadcastResult cdb() { return null; }
    default List<Long> tentativeIds() { return List.of(); }
}
