package model.core;

import java.util.List;
import model.instruction.Instruction.BranchInstruction;

record BranchContext(long id, int pc, boolean predictedTaken, int target, int fallThrough) {
    static BranchContext predict(Processor.Run run, InstructionInstance instance) {
        var instruction = (BranchInstruction) instance.instruction;
        boolean taken = run.predictor.predict(instruction.address());
        instance.predictedTaken = taken;
        return new BranchContext(instance.id, instruction.address(), taken,
                instruction.targetAddress(), instruction.address() + 4);
    }

    SimulationSnapshot.BranchView snapshot(List<Long> tentative) {
        return new SimulationSnapshot.BranchView(id, pc, predictedTaken, nextPc(predictedTaken),
                target, fallThrough, tentative);
    }

    boolean resolve(Processor.Run run, InstructionInstance branch, boolean taken) {
        run.predictor.update(pc, taken);
        branch.actualTaken = taken;
        run.lastBranch = new SimulationSnapshot.BranchResolution(id, pc, predictedTaken, taken, nextPc(taken));
        if (taken != predictedTaken) {
            run.pc = nextPc(taken);
            run.flushQueue();
            return true;
        }
        return false;
    }

    int nextPc(boolean taken) { return taken ? target : fallThrough; }
}
