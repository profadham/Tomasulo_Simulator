package model;

import java.nio.ByteBuffer;
import model.core.InstructionStatus;
import model.core.SimulationMode;
import model.core.SimulatorConfig;
import model.instruction.Opcode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.CsvSource;
import static model.SimulatorTestSupport.*;
import static org.junit.jupiter.api.Assertions.*;

class MemoryTest {
    @ParameterizedTest @EnumSource(SimulationMode.class)
    void allWidthsSignExtensionTruncationAndDependentAddresses(SimulationMode mode) {
        var cpu = processor("""
                ADDI R1,R0,#8
                SW R2,0(R1)
                LW R3,0(R1)
                LD R0,8(R1)
                SD R2,8(R1)
                LD R4,8(R1)
                S.S F1,24(R0)
                L.S F2,24(R0)
                S.D F3,32(R0)
                L.D F4,32(R0)
                """, """
                R2 long 0x180000001
                F1 float -1.25
                F3 double 6.125
                """, DEFAULTS.withMode(mode));
        finish(cpu);
        assertEquals(-2147483647L, r(cpu, 3));
        assertEquals(0x180000001L, r(cpu, 4));
        assertArrayEquals(new byte[]{(byte) 0x80, 0, 0, 1}, cpu.readMemory(8, 4));
        assertArrayEquals(new byte[]{0, 0, 0, 1, (byte) 0x80, 0, 0, 1}, cpu.readMemory(16, 8));
        assertEquals(f(cpu, 1), f(cpu, 2));
        assertEquals(f(cpu, 3), f(cpu, 4));
        assertEquals(0, r(cpu, 0));
        assertNull(cpu.getSnapshot().integerRegisters().getFirst().qi());
    }

    @Test void invalidAddressFaultsWithoutTouchingCache() {
        for (String assembly : new String[]{"LD R1,4(R0)", "SW R1,-4(R0)", "LD R1,4096(R0)"}) {
            var cpu = processor(assembly);
            assertThrows(IllegalStateException.class, cpu::tick);
            assertNotNull(cpu.getSnapshot().fault());
            assertEquals(0, cpu.getSnapshot().memory().misses());
            assertEquals(-1, history(cpu, 0).issueCycle());
            assertNull(cpu.getSnapshot().integerRegisters().get(1).qi());
            assertThrows(IllegalStateException.class, cpu::tick);
            cpu.reset();
            assertNull(cpu.getSnapshot().fault());
        }
    }

    @Test void crossBlockAccessCanExceedCacheCapacityAndChargesEachSegment() {
        var cpu = processor("LD R2,0(R0)\nSD R2,8(R0)", "@0 long 0x123456789abcde", cache(4, 4, 2, 3));
        finish(cpu);
        assertEquals(0x123456789abcdeL, r(cpu, 2));
        assertArrayEquals(cpu.readMemory(0, 8), cpu.readMemory(8, 8));
        assertEquals(4, cpu.getSnapshot().memory().misses());
        var resident = cpu.getSnapshot().memory().blocks().getFirst();
        assertTrue(resident.valid());
        assertThrows(UnsupportedOperationException.class, resident.bytes()::clear);
        assertEquals(10, history(cpu, 0).memoryEnd() - history(cpu, 0).memoryStart() + 1);
        assertEquals(10, history(cpu, 1).memoryEnd() - history(cpu, 1).memoryStart() + 1);
    }

    @Test void fullyAssociativeLruAndWriteAllocate() {
        var cpu = processor("""
                SW R1,0(R0)
                LW R2,8(R0)
                LW R3,0(R0)
                LW R4,16(R0)
                LW R5,8(R0)
                """, "R1 long 42", cache(16, 8, 2, 4));
        finish(cpu);
        assertEquals(4, cpu.getSnapshot().memory().misses());
        assertEquals(1, cpu.getSnapshot().memory().hits());
        assertEquals(42, r(cpu, 3));
        assertEquals(42, ByteBuffer.wrap(cpu.readMemory(0, 4)).getInt());
        assertEquals(6, history(cpu, 0).memoryEnd() - history(cpu, 0).memoryStart() + 1);
        assertEquals(2, history(cpu, 2).memoryEnd() - history(cpu, 2).memoryStart() + 1);
        var faster = processor("LW R1,0(R0)", "", cache(16, 8, 1, 1));
        var slower = processor("LW R1,0(R0)", "", cache(16, 8, 2, 4));
        finish(faster);
        finish(slower);
        assertEquals(4, slower.getCycle() - faster.getCycle());
    }

    @Test void overlappingLoadsAndStoresRespectAllOrderingDirections() {
        var cpu = processor("""
                SD R1,0(R0)
                LW R2,4(R0)
                SW R3,4(R0)
                SD R3,0(R0)
                """, "R1 long 0x1122334455667788\nR3 long 7", DEFAULTS);
        finish(cpu);
        assertEquals(0x55667788, r(cpu, 2));
        assertTrue(history(cpu, 0).memoryEnd() < history(cpu, 1).memoryStart());
        assertTrue(history(cpu, 1).memoryEnd() < history(cpu, 2).memoryStart());
        assertTrue(history(cpu, 2).memoryEnd() < history(cpu, 3).memoryStart());
        assertEquals(7, ByteBuffer.wrap(cpu.readMemory(0, 8)).getLong());
    }

    @ParameterizedTest
    @CsvSource(value = {
            "SD R1,0(R0) | LW R2,4(R0) | MEMORY_RAW_HAZARD",
            "LD R1,0(R0) | SW R2,4(R0) | MEMORY_WAR_HAZARD",
            "SD R1,0(R0) | SW R2,4(R0) | MEMORY_WAW_HAZARD"
    }, delimiter = '|')
    void overlappingMixedWidthsStallBeforeBufferAllocation(String older, String younger, InstructionStatus hazard) {
        var cpu = processor(older + "\n" + younger + "\nADDI R3,R0,#3",
                "R1 long 0x1122334455667788\nR2 long 7\n@0 long 0x12345678abcdef01", DEFAULTS);
        cpu.tick();
        cpu.tick();
        cpu.tick();
        var stalled = cpu.getSnapshot();
        assertEquals(hazard, stalled.queue().getFirst().status());
        assertEquals(-1, stalled.queue().getFirst().issueCycle());
        assertEquals(-1, history(cpu, 2).issueCycle());
        assertEquals(1, stalled.stations().stream().filter(slot -> slot.busy()).count());
        assertNull(stalled.integerRegisters().get(2).qi());
        assertNull(history(cpu, 1).station());

        while (history(cpu, 0).memoryEnd() < 0 && cpu.getCycle() < 30) {
            cpu.tick();
        }
        if (hazard == InstructionStatus.MEMORY_WAR_HAZARD) {
            assertEquals(InstructionStatus.WAITING_FOR_CDB, history(cpu, 0).status());
            assertEquals(InstructionStatus.MEMORY_WAR_HAZARD, history(cpu, 1).status());
            assertEquals(-1, history(cpu, 1).issueCycle());
        }
        finish(cpu);
        assertEquals(history(cpu, 0).completionCycle(), history(cpu, 1).issueCycle());
        assertEquals(history(cpu, 1).issueCycle() + 1, history(cpu, 2).issueCycle());
        assertTrue(history(cpu, 1).memoryStart() > history(cpu, 0).memoryEnd());
        if (hazard == InstructionStatus.MEMORY_RAW_HAZARD) {
            assertEquals(0x55667788L, r(cpu, 2));
        } else {
            assertEquals(7, ByteBuffer.wrap(cpu.readMemory(4, 4)).getInt());
        }
        if (hazard == InstructionStatus.MEMORY_WAR_HAZARD) {
            assertEquals(0x12345678abcdef01L, r(cpu, 1));
        }
    }

    @Test void missingBaseStallsFifoThenDisjointLoadBypassesStoreWaitingForData() {
        var config = latencies(Opcode.ADDI, 5, Opcode.MUL_D, 15);
        var cpu = processor("""
                ADDI R1,R0,#0
                MUL.D F1,F2,F3
                S.D F1,0(R1)
                LD R2,8(R0)
                """, "F2 double 2\nF3 double 3\n@8 long 99", config);
        for (int cycle = 0; cycle < 4; cycle++) {
            cpu.tick();
        }
        var waiting = cpu.getSnapshot();
        assertEquals(InstructionStatus.WAITING_FOR_ADDRESS, waiting.queue().getFirst().status());
        assertEquals(-1, history(cpu, 2).issueCycle());
        assertEquals(-1, history(cpu, 3).issueCycle());
        assertNull(waiting.integerRegisters().get(2).qi());
        assertTrue(waiting.stations().stream().noneMatch(slot -> slot.busy() && slot.address() != null));
        finish(cpu);
        assertEquals(history(cpu, 0).writeCycle(), history(cpu, 2).issueCycle());
        assertEquals(history(cpu, 2).issueCycle() + 1, history(cpu, 3).issueCycle());
        assertTrue(history(cpu, 3).memoryEnd() < history(cpu, 2).memoryStart());
        assertEquals(99, r(cpu, 2));
        assertEquals(6.0, ByteBuffer.wrap(cpu.readMemory(0, 8)).getDouble());
    }

    @Test void configuredAddressLatencyIsPaidWhileTheHeadIsUnissued() {
        var cpu = processor("LD R1,0(R0)\nADDI R2,R0,#5", "@0 long 42", latencies(Opcode.LD, 3));
        cpu.tick();
        cpu.tick();
        assertEquals(InstructionStatus.WAITING_FOR_ADDRESS, history(cpu, 0).status());
        assertEquals(-1, history(cpu, 0).issueCycle());
        assertEquals(-1, history(cpu, 1).issueCycle());
        assertTrue(cpu.getSnapshot().stations().stream().noneMatch(slot -> slot.busy()));
        finish(cpu);
        assertEquals(3, history(cpu, 0).issueCycle());
        assertEquals(4, history(cpu, 0).memoryStart());
        assertEquals(4, history(cpu, 1).issueCycle());
        assertEquals(42, r(cpu, 1));
    }

    @Test void partialFinalCacheBlockIsPaddedWithoutReadingPastMainMemory() {
        var config = new SimulatorConfig(DEFAULTS.instructionLatencies(), DEFAULTS.stationSizes(),
                12, 6, 1, 0, 8, DEFAULTS.mode());
        var cpu = processor("LD R1,0(R0)", "@0 long 123", config);
        finish(cpu);
        assertEquals(123, r(cpu, 1));
        assertEquals(2, cpu.getSnapshot().memory().misses());
    }

    private SimulatorConfig cache(int size, int block, int hit, int miss) {
        return new SimulatorConfig(DEFAULTS.instructionLatencies(), DEFAULTS.stationSizes(),
                size, block, hit, miss, 4096, DEFAULTS.mode());
    }
}
