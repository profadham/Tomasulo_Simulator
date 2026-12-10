package model.core;

import java.util.List;
import java.util.Map;
import model.bus.BroadcastResult;
import model.bus.ProducerTag;
import model.memory.MemoryUnit;
import model.register.RegisterFile;
import model.station.StationType;

public record SimulationSnapshot(long cycle, int pc, SimulationMode mode, boolean finished,
                                 long completed, List<InstructionView> history, List<InstructionView> queue,
                                 List<RegisterFile.View> integerRegisters, List<RegisterFile.View> fpRegisters,
                                 List<StationView> stations, List<PipelineView> pipeline,
                                 MemoryUnit.View memory, BroadcastResult cdb, BranchView branch,
                                 Map<Integer, Integer> branchCounters, BranchResolution lastBranch, String fault) {
    public SimulationSnapshot {
        history = List.copyOf(history);
        queue = List.copyOf(queue);
        integerRegisters = List.copyOf(integerRegisters);
        fpRegisters = List.copyOf(fpRegisters);
        stations = List.copyOf(stations);
        pipeline = List.copyOf(pipeline);
        branchCounters = Map.copyOf(branchCounters);
    }

    public double cpi() { return completed == 0 ? 0 : (double) cycle / completed; }

    public record InstructionView(long id, int pc, String assembly, InstructionStatus status,
                                  long fetchCycle, long issueCycle, long activationCycle, long executionStart,
                                  long executionEnd, long memoryStart, long memoryEnd, long writeCycle,
                                  long completionCycle, long flushCycle, String station, boolean tentative,
                                  Boolean predictedTaken, Boolean actualTaken) {}

    public record StationView(String tag, StationType group, Long id, String opcode,
                              Long vj, Long vk, ProducerTag qj, ProducerTag qk, Long address,
                              int remaining, InstructionStatus phase) {
        public boolean busy() { return id != null; }
    }

    public record PipelineView(String latch, Long id, String assembly, InstructionStatus status,
                               Long vj, Long vk, Long address, int remaining) {}
    public record BranchView(long id, int pc, boolean predictedTaken, int predictedPc, int target,
                             int fallThrough, List<Long> tentativeIds) {
        public BranchView { tentativeIds = List.copyOf(tentativeIds); }
    }
    public record BranchResolution(long id, int pc, boolean predictedTaken, boolean actualTaken, int nextPc) {}
}
