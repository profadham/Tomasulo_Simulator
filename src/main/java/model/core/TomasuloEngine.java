package model.core;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import model.bus.BroadcastResult;
import model.bus.CommonDataBus;
import model.execution.AddressUnit;
import model.instruction.Instruction.MemoryInstruction;
import model.register.ValueFormat;
import model.station.StationType;
import static model.core.InstructionStatus.*;

final class TomasuloEngine implements ExecutionEngine {
    private final Processor.Run run;
    private final EnumMap<StationType, List<Station>> groups = new EnumMap<>(StationType.class);
    private final List<Station> stations = new ArrayList<>();
    private final CommonDataBus bus = new CommonDataBus();
    private final MemoryHazardDetector memoryHazards = new MemoryHazardDetector();
    private final ArrayDeque<Station> tentative = new ArrayDeque<>();
    private BranchContext branch;
    private Station memoryOwner;

    TomasuloEngine(Processor.Run run) {
        this.run = run;
        bus.subscribe(run.integer);
        bus.subscribe(run.fp);
        for (StationType type : StationType.values()) {
            var group = new ArrayList<Station>();
            for (int index = 1; index <= run.config.stationSizes().get(type); index++) {
                var slot = new Station(type, index);
                group.add(slot);
                stations.add(slot);
                bus.subscribe(slot);
            }
            groups.put(type, group);
        }
    }

    @Override public void tick() {
        BranchContext startingBranch = branch;
        if (run.canFetch() && canFetch()) {
            run.queue.addLast(run.fetch());
        }
        InstructionInstance head = run.queue.peekFirst();
        boolean activating = startingBranch == null && !tentative.isEmpty();
        Station issueSlot = activating || head == null ? null : freeSlot(head);
        BroadcastResult winner = bus.select();

        advanceMemory();
        for (Station station : stations) {
            if (station.busy() && !station.instance.tentative) {
                execute(station);
            }
        }
        publish(winner);

        // Capture any same-cycle CDB result through the updated register file, then rename.
        if (startingBranch != null && branch == null) {
            return;
        }
        if (activating) {
            activate(tentative.removeFirst());
        } else if (head != null) {
            issue(head, issueSlot);
        }
    }

    private void issue(InstructionInstance head, Station issueSlot) {
        if (head.instruction instanceof MemoryInstruction memory && !prepareMemoryIssue(head, memory)) {
            return;
        }
        if (issueSlot == null) {
            head.status = WAITING_FOR_STATION;
            return;
        }
        run.queue.removeFirst();
        issueSlot.reserve(head, run.cycle, branch != null);
        if (branch == null) {
            activate(issueSlot);
        } else {
            tentative.addLast(issueSlot);
        }
    }

    private boolean prepareMemoryIssue(InstructionInstance head, MemoryInstruction memory) {
        // The correct path must be known before reading a base, checking addresses, or faulting.
        if (branch != null) {
            head.status = WAITING_FOR_BRANCH;
            return false;
        }
        if (head.effectiveAddress == null) {
            var base = memory.baseRegister();
            var operand = run.file(base).read(base.index());
            if (!operand.isReady()) {
                head.status = WAITING_FOR_ADDRESS;
                return false;
            }
            if (head.addressReadyCycle < 0) {
                head.addressReadyCycle = run.cycle + run.config.getLatency(head.opcode()) - 1;
            }
            if (run.cycle < head.addressReadyCycle) {
                head.status = WAITING_FOR_ADDRESS;
                return false;
            }
            long address = AddressUnit.calculate(operand.valueBits(), memory.offset());
            run.memory.validateAccess(address, memory.getAccessSize());
            head.effectiveAddress = address;
        }
        InstructionStatus hazard = memoryHazards.blockingStatus(head, stations);
        if (hazard != null) {
            head.status = hazard;
            return false;
        }
        return true;
    }

    private boolean canFetch() {
        InstructionInstance lastQueued = run.queue.peekLast();
        Station lastTentative = tentative.peekLast();
        return (lastQueued == null || !lastQueued.opcode().isBranch())
                && (lastTentative == null || !lastTentative.instance.opcode().isBranch());
    }

    private Station freeSlot(InstructionInstance head) {
        return groups.get(head.opcode().getStationType()).stream()
                .filter(slot -> !slot.busy()).findFirst().orElse(null);
    }

    private void activate(Station station) {
        station.activate(run);
        if (station.instance.opcode().isBranch()) {
            branch = BranchContext.predict(run, station.instance);
            run.pc = branch.nextPc(branch.predictedTaken());
        }
    }

    private void execute(Station station) {
        var entry = station.instance;
        if (entry.status == ISSUED || entry.status == WAITING_FOR_OPERANDS) {
            if (!station.operandsReady()) {
                entry.status = WAITING_FOR_OPERANDS;
                return;
            }
            entry.executionStart = run.cycle;
            entry.status = EXECUTING;
            station.unit.start(entry.opcode(), station.j.valueBits(), station.k.valueBits(),
                    run.config.getLatency(entry.opcode()));
        }
        if (entry.status != EXECUTING || !station.unit.tick()) {
            return;
        }
        entry.executionEnd = run.cycle;
        if (entry.opcode().isBranch()) {
            resolve(station);
        } else {
            requestBroadcast(station, station.unit.result());
        }
    }

    private void advanceMemory() {
        if (!run.memory.isBusy()) {
            stations.stream().filter(this::eligibleForMemory)
                    .min(Comparator.comparingLong(slot -> slot.instance.id)).ifPresent(this::startMemory);
        }
        var result = run.memory.tick();
        if (result == null) {
            return;
        }
        var entry = memoryOwner.instance;
        entry.memoryEnd = run.cycle;
        entry.executionEnd = run.cycle;
        if (entry.opcode().isStore()) {
            run.complete(entry, false);
            memoryOwner.clear();
        } else {
            requestBroadcast(memoryOwner, result.valueBits());
        }
        memoryOwner = null;
    }

    private boolean eligibleForMemory(Station slot) {
        if (!slot.busy() || slot.instance.status != WAITING_FOR_MEMORY
                || (slot.instance.opcode().isStore() && !slot.k.isReady())) {
            return false;
        }
        return memoryHazards.blockingStatus(slot.instance, stations) == null;
    }

    private void startMemory(Station slot) {
        var entry = slot.instance;
        long value = entry.opcode().isStore() ? slot.k.valueBits() : 0;
        run.memory.request(entry.id, entry.effectiveAddress, entry.opcode(), value);
        entry.executionStart = run.cycle;
        entry.memoryStart = run.cycle;
        entry.status = ACCESSING_MEMORY;
        memoryOwner = slot;
    }

    private void requestBroadcast(Station slot, long value) {
        slot.instance.status = WAITING_FOR_CDB;
        bus.request(new BroadcastResult(slot.tag(), value, ValueFormat.resultOf(slot.instance.opcode())));
    }

    private void publish(BroadcastResult winner) {
        bus.publish(winner);
        if (winner != null) {
            Station producer = stations.stream().filter(slot -> slot.busy() && slot.tag().equals(winner.tag()))
                    .findFirst().orElseThrow();
            run.complete(producer.instance, true);
            producer.clear();
        }
    }

    private void resolve(Station station) {
        if (branch.resolve(run, station.instance, station.unit.result() != 0)) {
            for (Station younger : tentative) {
                younger.instance.flush(run.cycle);
                younger.clear();
            }
            tentative.clear();
        }
        branch = null;
        run.complete(station.instance, false);
        station.clear();
    }

    @Override public boolean isDrained() {
        return branch == null && !bus.hasPending() && stations.stream().noneMatch(Station::busy);
    }

    @Override public BranchContext branch() { return branch; }
    @Override public BroadcastResult cdb() { return bus.current(); }
    @Override public List<Long> tentativeIds() {
        return tentative.stream().map(slot -> slot.instance.id).toList();
    }
    @Override public List<SimulationSnapshot.StationView> stations() {
        int remaining = run.memory.remaining();
        return stations.stream().map(slot -> slot.snapshot(remaining)).toList();
    }
}
