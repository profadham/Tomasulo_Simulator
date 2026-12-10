package model.core;

import static model.core.InstructionStatus.*;

/** Checks the requested byte range against older instructions still in memory buffers. */
final class MemoryHazardDetector {
    InstructionStatus blockingStatus(InstructionInstance younger, Iterable<Station> stations) {
        for (Station station : stations) {
            InstructionInstance older = station.instance;
            if (older == null || older.id >= younger.id || !older.opcode().isMemory()
                    || (older.opcode().isLoad() && younger.opcode().isLoad())) {
                continue;
            }
            if (older.effectiveAddress == null || younger.effectiveAddress == null) {
                return WAITING_FOR_ADDRESS;
            }
            if (overlaps(older, younger)) {
                if (younger.opcode().isLoad()) {
                    return MEMORY_RAW_HAZARD;
                }
                return older.opcode().isLoad() ? MEMORY_WAR_HAZARD : MEMORY_WAW_HAZARD;
            }
        }
        return null;
    }

    private boolean overlaps(InstructionInstance older, InstructionInstance younger) {
        long olderEnd = older.effectiveAddress + older.opcode().getAccessSize();
        long youngerEnd = younger.effectiveAddress + younger.opcode().getAccessSize();
        return older.effectiveAddress < youngerEnd && younger.effectiveAddress < olderEnd;
    }
}
