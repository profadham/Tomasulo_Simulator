package model;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import model.branch.BranchPredictor;
import model.core.InstructionStatus;
import model.core.SimulationMode;
import model.core.SimulationSnapshot;
import model.core.SimulatorConfig;
import model.instruction.Opcode;
import model.station.StationType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import simulator.LoopDemo;
import static model.SimulatorTestSupport.*;
import static org.junit.jupiter.api.Assertions.*;

class BranchAndPipelineTest {
    @ParameterizedTest @EnumSource(SimulationMode.class)
    void lectureLoopBranchesOnTheUpdatedIntegerAndStoresAtTheOriginalAddress(SimulationMode mode) {
        var settings = latencies(Opcode.MUL_D, 4, Opcode.BNEZ, 2);
        var config = new SimulatorConfig(settings.instructionLatencies(), settings.stationSizes(),
                128, 128, 1, 7, settings.memorySize(), mode);
        var initial = new StringBuilder("R1 long 80\nF2 double 1.33\n@0 double 99\n");
        for (int index = 1; index <= 10; index++) {
            initial.append("@").append(index * 8).append(" double ").append(index).append('\n');
        }
        var cpu = processor("""
                LOOP: L.D F0, 0(R1)
                MUL.D F4, F0, F2
                S.D F4, 0(R1)
                SUBI R1, R1, 8
                BNEZ R1, LOOP
                """, initial.toString(), config);

        if (mode == SimulationMode.TOMASULO) {
            while (cpu.getSnapshot().branch() == null && cpu.getCycle() < 50) {
                cpu.tick();
            }
            var branchIssued = cpu.getSnapshot();
            var branch = branchIssued.stations().stream()
                    .filter(slot -> slot.group() == StationType.BRANCH && slot.busy()).findFirst().orElseThrow();
            assertEquals(InstructionStatus.WAITING_FOR_OPERANDS, branch.phase());
            assertEquals(4, branch.qj().instructionId());
            assertEquals(0L, branch.vk());
            assertNull(branch.qk());
            cpu.tick();
            var integerWriteBack = cpu.getSnapshot();
            assertEquals(4, integerWriteBack.cdb().tag().instructionId());
            assertEquals(72, r(cpu, 1));
            var store = integerWriteBack.stations().stream()
                    .filter(slot -> Long.valueOf(3).equals(slot.id())).findFirst().orElseThrow();
            assertEquals(80L, store.address());
        }

        finish(cpu);
        var completed = cpu.getSnapshot().history().stream()
                .filter(row -> row.status() == InstructionStatus.COMPLETED).toList();
        assertEquals(50, completed.size());
        assertEquals(0, r(cpu, 1));
        assertEquals(99.0, ByteBuffer.wrap(cpu.readMemory(0, 8)).getDouble());
        for (int iteration = 0; iteration < 10; iteration++) {
            int index = 10 - iteration;
            assertEquals(index * 1.33, ByteBuffer.wrap(cpu.readMemory(index * 8, 8)).getDouble());
            var subtract = completed.get(iteration * 5 + 3);
            var branch = completed.get(iteration * 5 + 4);
            assertTrue(branch.executionStart() > subtract.writeCycle());
            assertEquals(2, branch.executionEnd() - branch.executionStart() + 1);
            assertEquals(-1, branch.writeCycle());
            assertEquals(iteration != 9, branch.actualTaken());
            assertEquals(iteration != 0, branch.predictedTaken());
        }
        assertEquals(1, cpu.getSnapshot().memory().misses());
        assertEquals(19, cpu.getSnapshot().memory().hits());
    }

    @Test void branchCountersStartWeaklyNotTakenSaturateAndKeepIndependentPcs() {
        var predictor = new BranchPredictor();
        assertFalse(predictor.predict(0));
        predictor.update(0, true);
        assertTrue(predictor.predict(0));
        for (int i = 0; i < 8; i++) { predictor.update(0, true); }
        assertEquals(3, predictor.getState(0));
        assertEquals(1, predictor.getState(4));
        for (int i = 0; i < 8; i++) { predictor.update(0, false); }
        assertEquals(0, predictor.getState(0));
    }

    @Test void flushDiscardsTentativeAluAndQueuedMemoryWorkAndKeepsOlderProducer() {
        var config = latencies(Opcode.BEQ, 5, Opcode.MUL_D, 12);
        var cpu = processor("""
                MUL.D F1,F2,F3
                BEQ R0,R0,target
                ADD.D F1,F3,F3
                ADD.D F2,F3,F3
                ADD.D F3,F2,F2
                SD R1,4(R0)
                ADD.D F1,F3,F3
                target: ADD.D F4,F1,F3
                """, "R1 long 99\nF2 double 2\nF3 double 3", config);
        for (int i = 0; i < 5; i++) { cpu.tick(); }
        assertEquals(3, cpu.getSnapshot().branch().tentativeIds().size());
        assertNull(cpu.getSnapshot().memory().activeInstruction());
        cpu.tick();
        assertEquals(InstructionStatus.WAITING_FOR_BRANCH, cpu.getSnapshot().queue().getFirst().status());
        assertEquals(-1, history(cpu, 5).issueCycle());
        finish(cpu);
        assertTrue(history(cpu, 2).issueCycle() > 0);
        assertEquals(-1, history(cpu, 2).activationCycle());
        assertEquals(InstructionStatus.FLUSHED, history(cpu, 2).status());
        assertEquals(-1, history(cpu, 5).issueCycle());
        assertEquals(InstructionStatus.FLUSHED, history(cpu, 5).status());
        assertEquals(0, cpu.getSnapshot().memory().misses());
        assertArrayEquals(new byte[32], cpu.readMemory(0, 32));
        assertEquals(6.0, Double.longBitsToDouble(f(cpu, 1)));
        assertEquals(9.0, Double.longBitsToDouble(f(cpu, 4)));
        assertEquals(3, cpu.getSnapshot().completed());
    }

    @Test void correctPredictionActivatesReservationsInOrderAndGatesNextBranch() {
        var config = latencies(Opcode.BNE, 5, Opcode.BEQ, 4);
        var cpu = processor("""
                BNE R0,R0,end
                ADDI R1,R0,#1
                ADDI R2,R1,#2
                BEQ R2,R2,end
                SD R2,0(R0)
                end: SUBI R3,R2,#1
                """, "", config);
        finish(cpu);
        var first = history(cpu, 1);
        var second = history(cpu, 2);
        var nextBranch = history(cpu, 3);
        assertTrue(first.issueCycle() < first.activationCycle());
        assertEquals(first.activationCycle() + 1, second.activationCycle());
        assertEquals(second.activationCycle() + 1, nextBranch.activationCycle());
        assertTrue(history(cpu, 4).fetchCycle() > nextBranch.activationCycle());
        assertEquals(2, r(cpu, 3));
        assertEquals(0, cpu.getSnapshot().memory().misses());
    }

    @ParameterizedTest @EnumSource(SimulationMode.class)
    void wrongPathWriterCannotReplaceRegisterOrTouchCache(SimulationMode mode) {
        var config = latencies(Opcode.BEQ, 5).withMode(mode);
        var cpu = processor("""
                BEQ R0,R0,target
                LW R1,0(R0)
                SW R0,0(R0)
                target: ADDI R2,R1,#1
                """, "R1 long 9\n@0 word 42", config);
        finish(cpu);
        assertEquals(InstructionStatus.FLUSHED, history(cpu, 1).status());
        assertEquals(-1, history(cpu, 1).executionStart());
        assertEquals(9, r(cpu, 1));
        assertEquals(10, r(cpu, 2));
        assertEquals(0, cpu.getSnapshot().memory().misses());
        assertEquals(42, ByteBuffer.wrap(cpu.readMemory(0, 4)).getInt());
    }

    @ParameterizedTest @EnumSource(SimulationMode.class)
    void requiredLoopHasCorrectDataOutcomesAndUniqueDynamicHistory(SimulationMode mode) throws Exception {
        var cpu = processor(LoopDemo.resource("loop.asm"), LoopDemo.resource("loop.init"), DEFAULTS.withMode(mode));
        var resolutions = new ArrayList<SimulationSnapshot.BranchResolution>();
        long previousId = -1;
        while (!cpu.isFinished() && cpu.getCycle() < 200) {
            cpu.tick();
            var last = cpu.getSnapshot().lastBranch();
            if (last != null && last.id() != previousId) {
                resolutions.add(last);
                previousId = last.id();
            }
        }
        assertTrue(cpu.isFinished());
        var snapshot = cpu.getSnapshot();
        assertEquals(26, snapshot.completed());
        assertEquals(List.of(true, true, true, false), resolutions.stream()
                .map(SimulationSnapshot.BranchResolution::actualTaken).toList());
        assertEquals(List.of(false, true, true, true), resolutions.stream()
                .map(SimulationSnapshot.BranchResolution::predictedTaken).toList());
        assertEquals(snapshot.history().size(), snapshot.history().stream().map(SimulationSnapshot.InstructionView::id)
                .distinct().count());
        assertEquals(32, r(cpu, 1));
        assertEquals(32, r(cpu, 2));
        assertEquals(4, Double.longBitsToDouble(f(cpu, 0)));
        assertEquals(9, Double.longBitsToDouble(f(cpu, 2)));
        for (int index = 0; index < 4; index++) {
            assertEquals(3 + 2 * index, ByteBuffer.wrap(cpu.readMemory(index * 8, 8)).getDouble());
        }
        assertEquals(4, snapshot.memory().misses());
        assertEquals(4, snapshot.memory().hits());
        assertEquals(2, snapshot.branchCounters().get(28));
    }

    @Test void regularPipelineOverlapsFourLatchesAndStallsForRawAndMemory() {
        var cpu = processor("""
                ADDI R1,R0,#8
                ADDI R2,R0,#4
                ADDI R3,R0,#6
                LD R4,0(R1)
                ADDI R5,R4,#3
                ADDI R6,R0,#9
                ADDI R7,R0,#7
                ADDI R8,R0,#8
                """, "@8 long 17", DEFAULTS.withMode(SimulationMode.REGULAR_PIPELINE));
        for (int i = 0; i < 4; i++) { cpu.tick(); }
        assertEquals(4, cpu.getSnapshot().pipeline().stream().filter(latch -> latch.id() != null).count());
        assertEquals(0, cpu.getSnapshot().completed());
        finish(cpu);
        assertEquals(20, r(cpu, 5));
        assertEquals(history(cpu, 3).writeCycle(), history(cpu, 4).issueCycle());
        assertTrue(history(cpu, 3).memoryEnd() - history(cpu, 3).memoryStart() >= 6);
        assertEquals(8, cpu.getSnapshot().completed());
    }

    @ParameterizedTest @EnumSource(SimulationMode.class)
    void predictedEndOfProgramWaitsForRedirectAndResetRestoresSnapshots(SimulationMode mode) {
        var cpu = processor("first: ADDI R1,R1,#1\nBNE R1,R2,first", "R2 long 2\n@0 long 42",
                DEFAULTS.withMode(mode));
        var original = cpu.getSnapshot();
        while (cpu.getSnapshot().branch() == null && cpu.getCycle() < 10) { cpu.tick(); }
        assertFalse(cpu.isFinished());
        assertEquals(8, cpu.getSnapshot().pc());
        finish(cpu);
        assertEquals(2, r(cpu, 1));
        var finished = cpu.getSnapshot();
        assertThrows(UnsupportedOperationException.class, finished.history()::clear);
        assertThrows(UnsupportedOperationException.class, finished.branchCounters()::clear);
        byte[] memory = cpu.readMemory(0, 8);
        memory[7] = 0;
        assertEquals(42, cpu.readMemory(0, 8)[7]);
        cpu.reset();
        assertEquals(original, cpu.getSnapshot());
        cpu.setMode(mode == SimulationMode.TOMASULO ? SimulationMode.REGULAR_PIPELINE : SimulationMode.TOMASULO);
        assertEquals(2, r(cpu, 2));
        assertEquals(0, r(cpu, 1));
        assertEquals(0, cpu.getCycle());
        assertEquals(42, cpu.readMemory(0, 8)[7]);
        assertEquals(4, finished.completed());
    }
}
