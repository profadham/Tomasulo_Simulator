package simulator;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.StringJoiner;
import model.core.Processor;
import model.core.SimulationMode;
import model.core.SimulatorConfig;
import parser.InitializationParser;
import parser.MIPSParser;

public final class LoopDemo {
    private LoopDemo() {}

    public static String resource(String name) throws IOException {
        try (var stream = LoopDemo.class.getResourceAsStream("/examples/" + name)) {
            if (stream == null) {
                throw new IOException("Missing example resource " + name);
            }
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    public static void main(String[] args) throws IOException {
        var program = new MIPSParser().parse(resource("loop.asm"));
        var initial = new InitializationParser().parse(resource("loop.init"));
        for (var mode : SimulationMode.values()) {
            var processor = new Processor(SimulatorConfig.defaults().withMode(mode), program, initial);
            while (!processor.isFinished() && processor.getCycle() < 1_000) {
                processor.tick();
            }
            if (!processor.isFinished()) {
                throw new IllegalStateException(mode + " did not finish the loop");
            }
            var snapshot = processor.getSnapshot();
            var memory = new StringJoiner(", ", "[", "]");
            for (int address = 0; address < 32; address += 8) {
                memory.add(Double.toString(ByteBuffer.wrap(processor.readMemory(address, 8)).getDouble()));
            }
            System.out.printf(java.util.Locale.ROOT, "%s | cycles %d | completed %d | CPI %.2f | memory %s%n",
                    mode, snapshot.cycle(), snapshot.completed(), snapshot.cpi(), memory);
        }
    }
}
