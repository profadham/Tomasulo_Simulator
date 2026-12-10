package model.core;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import model.branch.BranchPredictor;
import model.instruction.InstructionMemory;
import model.memory.MemoryUnit;
import model.register.RegisterFile;
import model.register.RegisterRef;
import model.register.RegisterRef.Kind;

/** Owns the clock, initialization and public model API. Call on the simulation thread. */
public final class Processor {
    static final class Run {
        final SimulatorConfig config;
        final InstructionMemory program;
        final MemoryUnit memory;
        final RegisterFile integer = new RegisterFile(Kind.INTEGER);
        final RegisterFile fp = new RegisterFile(Kind.FP);
        final BranchPredictor predictor = new BranchPredictor();
        final ArrayDeque<InstructionInstance> queue = new ArrayDeque<>();
        final List<InstructionInstance> history = new ArrayList<>();
        long cycle;
        long completed;
        int pc;
        String fault;
        SimulationSnapshot.BranchResolution lastBranch;

        Run(SimulatorConfig config, InstructionMemory program, InitialState initial) {
            this.config = config;
            this.program = program;
            memory = new MemoryUnit(config, initial.memoryBytes());
            initial.registers().forEach((ref, value) -> file(ref).write(ref.index(), value));
        }

        RegisterFile file(RegisterRef ref) { return ref.kind() == Kind.INTEGER ? integer : fp; }

        boolean canFetch() { return program.containsAddress(pc); }

        InstructionInstance fetch() {
            var instance = new InstructionInstance(history.size() + 1L, program.getInstruction(pc), cycle);
            history.add(instance);
            pc += 4;
            return instance;
        }

        void flushQueue() {
            queue.forEach(entry -> entry.flush(cycle));
            queue.clear();
        }

        void complete(InstructionInstance instance, boolean writeBack) {
            instance.complete(cycle, writeBack);
            completed++;
        }
    }

    private InitialState initial;
    private Run run;
    private ExecutionEngine engine;

    public Processor() {
        this(SimulatorConfig.defaults(), new InstructionMemory(List.of(), Map.of()), InitialState.empty());
    }

    public Processor(SimulatorConfig config, InstructionMemory program, InitialState initial) {
        loadProgram(program, initial, config);
    }

    public void loadProgram(InstructionMemory program, InitialState initial, SimulatorConfig config) {
        var nextRun = new Run(Objects.requireNonNull(config), Objects.requireNonNull(program),
                Objects.requireNonNull(initial));
        ExecutionEngine nextEngine = switch (config.mode()) {
            case TOMASULO -> new TomasuloEngine(nextRun);
            case REGULAR_PIPELINE -> new RegularPipelineEngine(nextRun);
        };
        this.initial = initial;
        this.run = nextRun;
        this.engine = nextEngine;
    }

    public void reset() { loadProgram(run.program, initial, run.config); }
    public void setMode(SimulationMode mode) { loadProgram(run.program, initial, run.config.withMode(mode)); }
    public long getCycle() { return run.cycle; }
    public InstructionMemory program() { return run.program; }
    public byte[] readMemory(long address, int size) { return run.memory.readBacking(address, size); }

    public boolean isFinished() {
        return run.fault == null && !run.canFetch() && run.queue.isEmpty()
                && !run.memory.isBusy() && engine.isDrained();
    }

    public void tick() {
        if (run.fault != null) {
            throw new IllegalStateException("Reset the simulation after the fault: " + run.fault);
        }
        if (isFinished()) {
            return;
        }
        run.cycle++;
        try {
            engine.tick();
        } catch (IllegalArgumentException | ArithmeticException fault) {
            run.fault = fault.getMessage();
            throw new IllegalStateException("Cycle " + run.cycle + ": " + run.fault, fault);
        }
    }

    public SimulationSnapshot getSnapshot() {
        BranchContext branch = engine.branch();
        return new SimulationSnapshot(run.cycle, run.pc, run.config.mode(), isFinished(), run.completed,
                run.history.stream().map(InstructionInstance::snapshot).toList(),
                run.queue.stream().map(InstructionInstance::snapshot).toList(),
                run.integer.snapshot(), run.fp.snapshot(), engine.stations(), engine.pipeline(),
                run.memory.snapshot(), engine.cdb(), branch == null ? null : branch.snapshot(engine.tentativeIds()),
                run.predictor.snapshot(), run.lastBranch, run.fault);
    }
}
