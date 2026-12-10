package model;

import java.nio.file.Files;
import java.nio.file.Path;
import model.instruction.Instruction.BranchInstruction;
import model.instruction.Instruction.IntegerInstruction;
import model.instruction.Instruction.LoadInstruction;
import model.instruction.Opcode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import parser.InitializationParser;
import parser.MIPSParser;
import static org.junit.jupiter.api.Assertions.*;

class ParserTest {
    @Test void labelsCaseHexAndCommentsPreserveOriginalInstructionText() {
        var program = new MIPSParser().parse("""
                # comment
                Entry: addi R1, R0, #-0x8 ; negative immediate
                L.D F0, +8(R1) // address
                bne r1, r0, ENTRY
                """);
        assertEquals(0, program.labels().get("ENTRY"));
        var integer = (IntegerInstruction) program.getInstruction(0);
        assertEquals(-8, integer.immediate());
        assertEquals("addi R1, R0, #-0x8", integer.assembly());
        assertEquals(8, ((LoadInstruction) program.getInstruction(4)).offset());
        assertEquals(0, ((BranchInstruction) program.getInstruction(8)).targetAddress());
        assertFalse(program.containsAddress(2));
        assertThrows(UnsupportedOperationException.class, program.instructions()::clear);
    }

    @Test void rejectsInvalidFormsWithSourceLine() {
        for (String line : new String[]{"ADDI F1,R0,#2", "SUBI R1,R32,#2", "LD R1,4(F1)",
                "BEQ R1,R0,missing", "DADDI R1,R0,1", "ADD_D F1,F2,F3", "ADDI R1,R0,#1,",
                "ADDI R1,R0,#0x-8"}) {
            var error = assertThrows(IllegalArgumentException.class, () -> new MIPSParser().parse("\n" + line));
            assertTrue(error.getMessage().startsWith("Line 2:"), error::getMessage);
        }
        assertThrows(IllegalArgumentException.class, () -> new MIPSParser().parse("x:\nX:"));
        assertThrows(IllegalArgumentException.class, () -> new InitializationParser().parse("F1 long 8"));
    }

    @Test void readsUtf8AssemblyFromDisk(@TempDir Path folder) throws Exception {
        Path file = Files.writeString(folder.resolve("program.s"), "\uFEFFADDI R1,R0,#-2 ; café\n");
        var entry = (IntegerInstruction) new MIPSParser().parse(file).getInstruction(0);
        assertEquals(-2, entry.immediate());
        assertEquals("ADDI R1,R0,#-2", entry.assembly());
    }

    @Test void parsesLectureBranchAsAnIntegerComparisonAgainstR0() {
        var program = new MIPSParser().parse("Loop: SUBI R1, R1, 8\nbnez R1, loop");
        var branch = (BranchInstruction) program.getInstruction(4);
        assertEquals(Opcode.BNEZ, branch.opcode());
        assertEquals("R1", branch.source1().toString());
        assertTrue(branch.source2().isZero());
        assertNull(branch.getDestination());
        assertEquals(0, branch.targetAddress());
        assertEquals("bnez R1, loop", branch.assembly());
        for (String invalid : new String[]{"BNEZ F1, loop", "BNEZ R1, R0, loop", "BNEZ R1, missing"}) {
            assertThrows(IllegalArgumentException.class, () -> new MIPSParser().parse("loop: " + invalid));
        }
    }
}
