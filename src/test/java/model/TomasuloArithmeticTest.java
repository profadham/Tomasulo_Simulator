package model;

import java.util.EnumMap;
import model.core.InstructionStatus;
import model.core.SimulatorConfig;
import model.instruction.Opcode;
import model.register.ValueFormat;
import model.station.StationType;
import org.junit.jupiter.api.Test;
import static model.SimulatorTestSupport.*;
import static org.junit.jupiter.api.Assertions.*;

class TomasuloArithmeticTest {
    @Test void independentArithmeticUsesPreciseIntegerAndIeeeFloatingPointValues() {
        var cpu = processor("""
                ADD.D F0,F1,F2
                SUB.D F3,F1,F2
                MUL.D F4,F1,F2
                DIV.D F5,F1,F2
                ADD.S F8,F6,F7
                SUB.S F9,F6,F7
                MUL.S F10,F6,F7
                DIV.S F11,F6,F13
                ADDI R2,R1,#1
                SUBI R3,R1,#2
                ADDI R0,R1,#2
                """, """
                R0 long 99
                R1 long 9007199254740993
                F1 double 6.0
                F2 double 2.0
                F6 float 16777216
                F7 float 1
                F13 float 0
                """, DEFAULTS);
        finish(cpu);
        assertEquals(8.0, Double.longBitsToDouble(f(cpu, 0)));
        assertEquals(4.0, Double.longBitsToDouble(f(cpu, 3)));
        assertEquals(12.0, Double.longBitsToDouble(f(cpu, 4)));
        assertEquals(3.0, Double.longBitsToDouble(f(cpu, 5)));
        assertEquals(ValueFormat.singleBits(16777216f), f(cpu, 8));
        assertEquals(ValueFormat.singleBits(16777215f), f(cpu, 9));
        assertEquals(ValueFormat.singleBits(16777216f), f(cpu, 10));
        assertEquals(ValueFormat.singleBits(Float.POSITIVE_INFINITY), f(cpu, 11));
        assertEquals(9007199254740994L, r(cpu, 2));
        assertEquals(9007199254740991L, r(cpu, 3));
        assertEquals(0, r(cpu, 0));
        assertNull(cpu.getSnapshot().integerRegisters().getFirst().qi());
    }

    @Test void rawWarAndWawKeepTheCorrectProducerAtEachConsumer() {
        var cpu = processor("""
                MUL.D F2,F4,F6
                ADD.D F8,F2,F10
                SUB.D F2,F12,F14
                """, """
                F4 double 2
                F6 double 3
                F10 double 1
                F12 double 12
                F14 double 3
                """, DEFAULTS);
        finish(cpu);
        assertEquals(7.0, Double.longBitsToDouble(f(cpu, 8)));
        assertEquals(9.0, Double.longBitsToDouble(f(cpu, 2)));
        assertTrue(history(cpu, 2).writeCycle() < history(cpu, 0).writeCycle());
        assertEquals(history(cpu, 0).writeCycle() + 1, history(cpu, 1).executionStart());
    }

    @Test void selfReadWriteCapturesOldValueAndMatchesTheCycleConvention() {
        var cpu = processor("""
                ADD.D F2,F2,F6
                SUB.D F8,F2,F6
                ADDI R1,R1,#8
                """, "F2 double 3\nF6 double 2\nR1 long 8", DEFAULTS);
        finish(cpu);
        assertEquals(5.0, Double.longBitsToDouble(f(cpu, 2)));
        assertEquals(3.0, Double.longBitsToDouble(f(cpu, 8)));
        assertEquals(16, r(cpu, 1));
        var first = history(cpu, 0);
        var second = history(cpu, 1);
        assertArrayEquals(new long[]{1, 2, 3, 4},
                new long[]{first.issueCycle(), first.executionStart(), first.executionEnd(), first.writeCycle()});
        assertArrayEquals(new long[]{2, 5, 6, 7},
                new long[]{second.issueCycle(), second.executionStart(), second.executionEnd(), second.writeCycle()});
    }

    @Test void exhaustedHeadStallsFifoAndSlotCannotBeReallocatedDuringWriteback() {
        var slots = new EnumMap<StationType, Integer>(DEFAULTS.stationSizes());
        slots.put(StationType.FP_ADD, 1);
        var config = new SimulatorConfig(DEFAULTS.instructionLatencies(), slots, 64, 8, 1, 6, 4096, DEFAULTS.mode());
        var cpu = processor("ADD.D F1,F0,F0\nADD.D F2,F0,F0\nADDI R1,R0,#1", "", config);
        cpu.tick();
        cpu.tick();
        assertEquals(InstructionStatus.WAITING_FOR_STATION, history(cpu, 1).status());
        assertEquals(1, cpu.getSnapshot().queue().size());
        finish(cpu);
        assertEquals(4, history(cpu, 0).writeCycle());
        assertEquals(5, history(cpu, 1).issueCycle());
        assertEquals(6, history(cpu, 2).issueCycle());
    }

    @Test void completesTogetherButOnlyOldestUsesCdbAndLoserKeepsSlot() {
        var cpu = processor("ADD.D F1,F0,F0\nADDI R1,R0,#5", "", DEFAULTS);
        for (int cycle = 0; cycle < 4; cycle++) {
            cpu.tick();
        }
        assertEquals(1, cpu.getSnapshot().cdb().tag().instructionId());
        assertEquals(InstructionStatus.WAITING_FOR_CDB, history(cpu, 1).status());
        assertTrue(cpu.getSnapshot().stations().stream().anyMatch(slot -> Long.valueOf(2).equals(slot.id())));
        assertFalse(cpu.isFinished());
        cpu.tick();
        assertEquals(2, cpu.getSnapshot().cdb().tag().instructionId());
        assertTrue(cpu.isFinished());
    }

    @Test void sameCycleIssueReadsBroadcastAndNewRenameWins() {
        var cpu = processor("""
                ADDI R1,R0,#7
                ADD.D F1,F0,F0
                ADDI R1,R1,#2
                ADDI R2,R1,#3
                """);
        cpu.tick();
        cpu.tick();
        cpu.tick();
        assertEquals(3, cpu.getSnapshot().integerRegisters().get(1).qi().instructionId());
        assertEquals(3, history(cpu, 0).writeCycle());
        assertEquals(3, history(cpu, 2).issueCycle());
        finish(cpu);
        assertEquals(9, r(cpu, 1));
        assertEquals(12, r(cpu, 2));
        assertEquals(4, history(cpu, 2).executionStart());
    }

    @Test void reusedStationHasDifferentProducerIdentity() {
        var config = latencies(Opcode.MUL_D, 1);
        var cpu = processor("MUL.D F1,F0,F0\nMUL.D F2,F0,F0\nMUL.D F3,F0,F0", "", config);
        finish(cpu);
        assertEquals(4, history(cpu, 2).issueCycle());
        assertNotEquals(history(cpu, 1).station(), history(cpu, 2).station());
        assertEquals(history(cpu, 0).station(), history(cpu, 2).station());
    }
}
