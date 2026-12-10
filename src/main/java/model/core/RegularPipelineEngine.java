package model.core;

import java.util.List;
import model.core.InitialState.RegisterValue;
import model.instruction.Instruction.IntegerInstruction;
import model.instruction.Instruction.MemoryInstruction;
import model.register.RegisterRef;
import model.register.ValueFormat;
import static model.core.InstructionStatus.*;

final class RegularPipelineEngine implements ExecutionEngine {
    private final Processor.Run run;
    private PipelineLatch idEx;
    private PipelineLatch exMem;
    private PipelineLatch memWb;
    private BranchContext branch;

    RegularPipelineEngine(Processor.Run run) { this.run = run; }

    @Override public void tick() {
        // Visit downstream stages first, so each entry advances at most one latch per tick.
        writeBack();
        advanceMemory();
        boolean redirected = execute();
        if (!redirected) {
            decode();
            fetch();
        }
    }

    private void writeBack() {
        if (memWb == null) {
            return;
        }
        var entry = memWb.instance;
        var destination = entry.instruction.getDestination();
        if (destination != null) {
            run.file(destination).write(destination.index(),
                    new RegisterValue(memWb.result, ValueFormat.resultOf(entry.opcode())));
        }
        run.complete(entry, destination != null);
        memWb = null;
    }

    private void advanceMemory() {
        if (exMem == null) {
            return;
        }
        var entry = exMem.instance;
        if (entry.opcode().isMemory()) {
            if (entry.memoryStart == -1) {
                run.memory.request(entry.id, exMem.address, entry.opcode(), exMem.k);
                entry.memoryStart = run.cycle;
                entry.status = ACCESSING_MEMORY;
            }
            var completion = run.memory.tick();
            if (completion == null) {
                return;
            }
            exMem.result = completion.valueBits();
            entry.memoryEnd = run.cycle;
        }
        entry.status = WAITING_FOR_PIPELINE;
        memWb = exMem;
        exMem = null;
    }

    private boolean execute() {
        if (idEx == null) {
            return false;
        }
        var entry = idEx.instance;
        boolean redirected = false;
        if (entry.executionStart == -1) {
            entry.executionStart = run.cycle;
            entry.status = EXECUTING;
            long k = entry.instruction instanceof MemoryInstruction memory ? memory.offset() : idEx.k;
            idEx.unit.start(entry.opcode(), idEx.j, k, run.config.getLatency(entry.opcode()));
        }
        if (entry.executionEnd == -1) {
            if (!idEx.unit.tick()) {
                return false;
            }
            entry.executionEnd = run.cycle;
            idEx.result = idEx.unit.result();
            if (entry.opcode().isMemory()) {
                idEx.address = idEx.result;
                run.memory.validateAccess(idEx.address, entry.opcode().getAccessSize());
            } else if (entry.opcode().isBranch()) {
                redirected = branch.resolve(run, entry, idEx.result != 0);
                branch = null;
            }
        }
        entry.status = WAITING_FOR_PIPELINE;
        if (exMem == null) {
            entry.status = entry.opcode().isMemory() ? WAITING_FOR_MEMORY : WAITING_FOR_PIPELINE;
            exMem = idEx;
            idEx = null;
        }
        return redirected;
    }

    private void decode() {
        var entry = run.queue.peekFirst();
        if (entry == null) {
            return;
        }
        if (idEx != null) {
            entry.status = WAITING_FOR_PIPELINE;
            return;
        }

        var instruction = entry.instruction;
        var sources = instruction.getSources();
        if (sources.stream().anyMatch(source -> pending(source, exMem) || pending(source, memWb))) {
            entry.status = WAITING_FOR_OPERANDS;
            return;
        }
        long j = read(sources.getFirst());
        long k = sources.size() == 2 ? read(sources.get(1))
                : instruction instanceof IntegerInstruction integer ? integer.immediate() : 0;
        run.queue.removeFirst();
        idEx = new PipelineLatch(entry, j, k);
        entry.issueCycle = run.cycle;
        entry.activationCycle = run.cycle;
        entry.status = ISSUED;
        if (entry.opcode().isBranch() && entry.predictedTaken == null) {
            predict(entry);
        }
    }

    private long read(RegisterRef ref) {
        return run.file(ref).read(ref.index()).valueBits();
    }

    private boolean pending(RegisterRef source, PipelineLatch latch) {
        return !source.isZero() && latch != null && source.equals(latch.instance.instruction.getDestination());
    }

    private void fetch() {
        if (run.queue.isEmpty() && run.canFetch()) {
            var entry = run.fetch();
            run.queue.addLast(entry);
            if (entry.opcode().isBranch() && branch == null) {
                predict(entry);
            }
        }
    }

    private void predict(InstructionInstance entry) {
        branch = BranchContext.predict(run, entry);
        run.pc = branch.nextPc(branch.predictedTaken());
    }

    @Override public boolean isDrained() {
        return idEx == null && exMem == null && memWb == null && branch == null;
    }

    @Override public BranchContext branch() { return branch; }

    @Override public List<SimulationSnapshot.PipelineView> pipeline() {
        return List.of(PipelineLatch.view("IF/ID", run.queue.peekFirst(), null, null, null, 0),
                PipelineLatch.snapshot("ID/EX", idEx, idEx == null ? 0 : idEx.unit.remaining()),
                PipelineLatch.snapshot("EX/MEM", exMem, run.memory.remaining()),
                PipelineLatch.snapshot("MEM/WB", memWb, 0));
    }
}
