package model.core;

import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import model.instruction.Opcode;
import model.station.StationType;

public record SimulatorConfig(Map<Opcode, Integer> instructionLatencies,
                              Map<StationType, Integer> stationSizes,
                              int cacheSize, int cacheBlockSize, int cacheHitLatency,
                              int cacheMissPenalty, int memorySize, SimulationMode mode) {
    public SimulatorConfig {
        instructionLatencies = Map.copyOf(instructionLatencies);
        stationSizes = Map.copyOf(stationSizes);
        Objects.requireNonNull(mode);
        for (Opcode opcode : Opcode.values()) {
            positive(instructionLatencies.get(opcode), opcode.assembly() + " latency");
        }
        for (StationType type : StationType.values()) {
            positive(stationSizes.get(type), type + " slots");
        }
        positive(cacheSize, "Cache size");
        positive(cacheBlockSize, "Block size");
        positive(cacheHitLatency, "Cache hit latency");
        positive(memorySize, "Memory size");
        if (cacheSize % cacheBlockSize != 0) {
            throw new IllegalArgumentException("Cache size must be divisible by block size");
        }
        if (cacheMissPenalty < 0 || (long) cacheMissPenalty + cacheHitLatency > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("Invalid cache miss penalty");
        }
    }

    private static void positive(Integer value, String label) {
        if (value == null || value <= 0) {
            throw new IllegalArgumentException(label + " must be positive");
        }
    }

    public int getLatency(Opcode opcode) { return instructionLatencies.get(opcode); }

    public SimulatorConfig withMode(SimulationMode newMode) {
        return new SimulatorConfig(instructionLatencies, stationSizes, cacheSize, cacheBlockSize,
                cacheHitLatency, cacheMissPenalty, memorySize, newMode);
    }

    public static SimulatorConfig defaults() {
        var latencies = new EnumMap<Opcode, Integer>(Opcode.class);
        for (Opcode opcode : Opcode.values()) {
            latencies.put(opcode, switch (opcode) {
                case ADD_D, ADD_S, SUB_D, SUB_S -> 2;
                case MUL_D, MUL_S -> 6;
                case DIV_D, DIV_S -> 12;
                default -> 1;
            });
        }
        return new SimulatorConfig(latencies, Map.of(
                StationType.FP_ADD, 3, StationType.FP_MUL, 2, StationType.INTEGER, 2,
                StationType.BRANCH, 1, StationType.LOAD, 3, StationType.STORE, 3),
                64, 8, 1, 6, 4096, SimulationMode.TOMASULO);
    }
}
