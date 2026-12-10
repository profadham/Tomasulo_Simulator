package model;

import java.util.EnumMap;
import model.core.Processor;
import model.core.SimulatorConfig;
import model.core.SimulationSnapshot.InstructionView;
import model.instruction.Opcode;
import parser.InitializationParser;
import parser.MIPSParser;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class SimulatorTestSupport {
    static final SimulatorConfig DEFAULTS = SimulatorConfig.defaults();

    private SimulatorTestSupport() {}

    static Processor processor(String assembly, String init, SimulatorConfig config) {
        return new Processor(config, new MIPSParser().parse(assembly), new InitializationParser().parse(init));
    }

    static Processor processor(String assembly) {
        return processor(assembly, "", DEFAULTS);
    }

    static SimulatorConfig latencies(Object... overrides) {
        var latencies = new EnumMap<Opcode, Integer>(DEFAULTS.instructionLatencies());
        for (int index = 0; index < overrides.length; index += 2) {
            latencies.put((Opcode) overrides[index], (Integer) overrides[index + 1]);
        }
        return new SimulatorConfig(latencies, DEFAULTS.stationSizes(), DEFAULTS.cacheSize(),
                DEFAULTS.cacheBlockSize(), DEFAULTS.cacheHitLatency(), DEFAULTS.cacheMissPenalty(),
                DEFAULTS.memorySize(), DEFAULTS.mode());
    }

    static void finish(Processor processor) {
        while (!processor.isFinished() && processor.getCycle() < 1_000) {
            processor.tick();
        }
        assertTrue(processor.isFinished(), "simulation did not drain");
    }

    static InstructionView history(Processor processor, int index) {
        return processor.getSnapshot().history().get(index);
    }

    static long r(Processor processor, int index) {
        return processor.getSnapshot().integerRegisters().get(index).valueBits();
    }

    static long f(Processor processor, int index) {
        return processor.getSnapshot().fpRegisters().get(index).valueBits();
    }
}
