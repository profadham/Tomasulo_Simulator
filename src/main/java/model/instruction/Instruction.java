package model.instruction;

import java.util.List;
import model.register.RegisterRef;

/** Static instruction. A null destination denotes an instruction that does not write a register. */
public sealed interface Instruction {
    Opcode opcode();
    String assembly();
    int address();
    RegisterRef getDestination();
    List<RegisterRef> getSources();

    record FPInstruction(Opcode opcode, String assembly, int address,
                         RegisterRef destination, RegisterRef source1, RegisterRef source2)
            implements Instruction {
        public RegisterRef getDestination() { return destination; }
        public List<RegisterRef> getSources() { return List.of(source1, source2); }
    }

    record IntegerInstruction(Opcode opcode, String assembly, int address,
                              RegisterRef destination, RegisterRef source, long immediate)
            implements Instruction {
        public RegisterRef getDestination() { return destination; }
        public List<RegisterRef> getSources() { return List.of(source); }
    }

    sealed interface MemoryInstruction extends Instruction {
        RegisterRef baseRegister();
        long offset();
        default int getAccessSize() { return opcode().getAccessSize(); }
    }

    record LoadInstruction(Opcode opcode, String assembly, int address,
                           RegisterRef destination, RegisterRef baseRegister, long offset)
            implements MemoryInstruction {
        public RegisterRef getDestination() { return destination; }
        public List<RegisterRef> getSources() { return List.of(baseRegister); }
    }

    record StoreInstruction(Opcode opcode, String assembly, int address,
                            RegisterRef source, RegisterRef baseRegister, long offset)
            implements MemoryInstruction {
        public RegisterRef getDestination() { return null; }
        public List<RegisterRef> getSources() { return List.of(baseRegister, source); }
    }

    record BranchInstruction(Opcode opcode, String assembly, int address,
                             RegisterRef source1, RegisterRef source2, int targetAddress)
            implements Instruction {
        public RegisterRef getDestination() { return null; }
        public List<RegisterRef> getSources() { return List.of(source1, source2); }
    }
}
