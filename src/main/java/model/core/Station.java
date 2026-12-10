package model.core;

import model.bus.BroadcastResult;
import model.bus.CommonDataBus;
import model.bus.ProducerTag;
import model.execution.FunctionalUnit;
import model.instruction.Instruction.IntegerInstruction;
import model.register.Operand;
import model.station.StationType;

/** A configured station or memory buffer. Memory work also uses the address and data phases. */
final class Station implements CommonDataBus.Listener {
    final String name;
    final StationType type;
    final FunctionalUnit unit = new FunctionalUnit();
    InstructionInstance instance;
    Operand j;
    Operand k;

    Station(StationType type, int index) {
        this.type = type;
        this.name = type.prefix() + index;
    }

    boolean busy() { return instance != null; }
    ProducerTag tag() { return new ProducerTag(name, instance.id); }

    void reserve(InstructionInstance entry, long cycle, boolean tentative) {
        instance = entry;
        entry.issueCycle = cycle;
        entry.station = name;
        entry.tentative = tentative;
        entry.status = tentative ? InstructionStatus.WAITING_FOR_BRANCH : InstructionStatus.ISSUED;
    }

    void activate(Processor.Run run) {
        var instruction = instance.instruction;
        var sources = instruction.getSources();
        var first = sources.getFirst();
        j = run.file(first).read(first.index());
        if (sources.size() == 2) {
            var second = sources.get(1);
            k = run.file(second).read(second.index());
        } else if (instruction instanceof IntegerInstruction integer) {
            k = Operand.ready(integer.immediate());
        }
        // Capture all sources before assigning the new destination tag.
        var destination = instruction.getDestination();
        if (destination != null) {
            run.file(destination).rename(destination.index(), tag());
        }
        instance.activationCycle = run.cycle;
        instance.tentative = false;
        if (instruction.opcode().isMemory()) {
            instance.status = InstructionStatus.WAITING_FOR_MEMORY;
        } else {
            instance.status = operandsReady() ? InstructionStatus.ISSUED : InstructionStatus.WAITING_FOR_OPERANDS;
        }
    }

    boolean operandsReady() {
        return j.isReady() && k.isReady();
    }

    @Override public void acceptResult(BroadcastResult result) {
        if (j != null) { j.acceptResult(result); }
        if (k != null) { k.acceptResult(result); }
    }

    void clear() {
        instance = null;
        j = null;
        k = null;
    }

    SimulationSnapshot.StationView snapshot(int memoryRemaining) {
        return new SimulationSnapshot.StationView(name, type, busy() ? instance.id : null,
                busy() ? instance.opcode().assembly() : "", j == null ? null : j.valueBits(),
                k == null ? null : k.valueBits(), j == null ? null : j.producer(),
                k == null ? null : k.producer(), busy() ? instance.effectiveAddress : null, !busy() ? 0 :
                instance.status == InstructionStatus.ACCESSING_MEMORY ? memoryRemaining :
                instance.status == InstructionStatus.EXECUTING ? unit.remaining() : 0,
                busy() ? instance.status : null);
    }
}
