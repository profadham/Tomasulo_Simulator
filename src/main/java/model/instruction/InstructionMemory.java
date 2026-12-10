package model.instruction;

import java.util.List;
import java.util.Map;

public record InstructionMemory(List<Instruction> instructions, Map<String, Integer> labels) {
    public InstructionMemory {
        instructions = List.copyOf(instructions);
        labels = Map.copyOf(labels);
        for (int index = 0; index < instructions.size(); index++) {
            if (instructions.get(index).address() != index * 4) {
                throw new IllegalArgumentException("Instructions must occupy consecutive four-byte addresses");
            }
        }
    }

    public boolean containsAddress(int address) {
        return address >= 0 && address % 4 == 0 && address / 4 < instructions.size();
    }

    public Instruction getInstruction(int address) {
        if (!containsAddress(address)) {
            throw new IllegalArgumentException("No instruction at PC " + address);
        }
        return instructions.get(address / 4);
    }
}
