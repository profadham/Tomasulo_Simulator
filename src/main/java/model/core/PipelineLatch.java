package model.core;

import model.execution.FunctionalUnit;

final class PipelineLatch {
    final InstructionInstance instance;
    final long j;
    final long k;
    final FunctionalUnit unit = new FunctionalUnit();
    Long address;
    long result;

    PipelineLatch(InstructionInstance instance, long j, long k) {
        this.instance = instance;
        this.j = j;
        this.k = k;
    }

    static SimulationSnapshot.PipelineView snapshot(String name, PipelineLatch latch, int remaining) {
        if (latch == null) {
            return view(name, null, null, null, null, 0);
        }
        return view(name, latch.instance, latch.j, latch.k, latch.address, remaining);
    }

    static SimulationSnapshot.PipelineView view(String name, InstructionInstance entry,
                                                Long j, Long k, Long address, int remaining) {
        return new SimulationSnapshot.PipelineView(name, entry == null ? null : entry.id,
                entry == null ? "" : entry.instruction.assembly(), entry == null ? null : entry.status,
                j, k, address, remaining);
    }
}
