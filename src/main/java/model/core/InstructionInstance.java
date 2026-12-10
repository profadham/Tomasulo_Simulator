package model.core;

import model.instruction.Instruction;
import model.instruction.Opcode;

final class InstructionInstance {
    final long id;
    final Instruction instruction;
    final long fetchCycle;
    InstructionStatus status = InstructionStatus.FETCHED;
    long issueCycle = -1;
    long activationCycle = -1;
    long executionStart = -1;
    long executionEnd = -1;
    long memoryStart = -1;
    long memoryEnd = -1;
    long writeCycle = -1;
    long completionCycle = -1;
    long flushCycle = -1;
    long addressReadyCycle = -1;
    Long effectiveAddress;
    String station;
    boolean tentative;
    Boolean predictedTaken;
    Boolean actualTaken;

    InstructionInstance(long id, Instruction instruction, long fetchCycle) {
        this.id = id;
        this.instruction = instruction;
        this.fetchCycle = fetchCycle;
    }

    Opcode opcode() { return instruction.opcode(); }

    void complete(long cycle, boolean writeBack) {
        if (writeBack) {
            writeCycle = cycle;
        }
        completionCycle = cycle;
        status = InstructionStatus.COMPLETED;
    }

    void flush(long cycle) {
        status = InstructionStatus.FLUSHED;
        tentative = false;
        flushCycle = cycle;
    }

    SimulationSnapshot.InstructionView snapshot() {
        return new SimulationSnapshot.InstructionView(id, instruction.address(), instruction.assembly(), status,
                fetchCycle, issueCycle, activationCycle, executionStart, executionEnd, memoryStart, memoryEnd,
                writeCycle, completionCycle, flushCycle, station, tentative, predictedTaken, actualTaken);
    }
}
