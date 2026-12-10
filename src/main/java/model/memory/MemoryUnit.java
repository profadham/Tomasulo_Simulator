package model.memory;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.List;
import model.core.SimulatorConfig;
import model.instruction.Opcode;

public final class MemoryUnit {
    public record Completion(long instructionId, long valueBits) {}
    public record View(List<Cache.BlockView> blocks, long hits, long misses,
                       Long activeInstruction, Long segmentAddress, Boolean hit, int remaining) {
        public View { blocks = List.copyOf(blocks); }
    }

    private static final class Request {
        final long id;
        final long address;
        final Opcode opcode;
        final byte[] bytes;
        int transferred;
        int remaining;
        Cache.Block hitBlock;

        Request(long id, long address, Opcode opcode, byte[] bytes) {
            this.id = id;
            this.address = address;
            this.opcode = opcode;
            this.bytes = bytes;
        }
    }

    private final MainMemory memory;
    private final Cache cache;
    private final SimulatorConfig config;
    private Request active;
    private long hits;
    private long misses;

    public MemoryUnit(SimulatorConfig config, java.util.Map<Long, Byte> initialization) {
        this.config = config;
        memory = new MainMemory(config.memorySize());
        initialization.forEach((address, value) -> memory.write(address, new byte[] {value}));
        cache = new Cache(config.cacheSize(), config.cacheBlockSize());
    }

    public boolean isBusy() { return active != null; }
    public int remaining() { return active == null ? 0 : active.remaining; }
    public byte[] readBacking(long address, int size) { return memory.read(address, size); }

    public void validateAccess(long address, int width) {
        memory.validateRange(address, width);
        if (address % width != 0) {
            throw new IllegalArgumentException("Unaligned memory address " + address + " for " + width + " bytes");
        }
    }

    public void request(long id, long address, Opcode opcode, long storeValue) {
        if (isBusy()) {
            throw new IllegalStateException("Memory port is occupied");
        }
        int width = opcode.getAccessSize();
        validateAccess(address, width);
        byte[] bytes = opcode.isStore() ? encode(storeValue, width) : new byte[width];
        active = new Request(id, address, opcode, bytes);
        planSegment();
    }

    private void planSegment() {
        long tag = (active.address + active.transferred) / config.cacheBlockSize();
        active.hitBlock = cache.find(tag);
        active.remaining = config.cacheHitLatency();
        if (active.hitBlock == null) {
            misses++;
            active.remaining += config.cacheMissPenalty();
        } else {
            hits++;
        }
    }

    public Completion tick() {
        if (active == null || --active.remaining > 0) {
            return null;
        }
        int blockSize = config.cacheBlockSize();
        long address = active.address + active.transferred;
        int offset = (int) (address % blockSize);
        int length = Math.min(blockSize - offset, active.bytes.length - active.transferred);
        Cache.Block block = active.hitBlock == null ? cache.fill(address / blockSize, memory) : active.hitBlock;
        if (active.opcode.isStore()) {
            System.arraycopy(active.bytes, active.transferred, block.bytes, offset, length);
            memory.write(address, Arrays.copyOfRange(active.bytes, active.transferred, active.transferred + length));
        } else {
            System.arraycopy(block.bytes, offset, active.bytes, active.transferred, length);
        }
        cache.touch(block);
        active.transferred += length;
        if (active.transferred < active.bytes.length) {
            planSegment();
            return null;
        }
        long value = active.opcode.isLoad() ? decode(active.opcode, active.bytes) : 0;
        var result = new Completion(active.id, value);
        active = null;
        return result;
    }

    public View snapshot() {
        return new View(cache.snapshot(), hits, misses, active == null ? null : active.id,
                active == null ? null : active.address + active.transferred,
                active == null ? null : active.hitBlock != null, active == null ? 0 : active.remaining);
    }

    public static byte[] encode(long bits, int width) {
        var buffer = ByteBuffer.allocate(width);
        switch (width) {
            case 1 -> buffer.put((byte) bits);
            case 4 -> buffer.putInt((int) bits);
            case 8 -> buffer.putLong(bits);
            default -> throw new IllegalArgumentException("Unsupported data width " + width);
        }
        return buffer.array();
    }

    private static long decode(Opcode opcode, byte[] bytes) {
        ByteBuffer buffer = ByteBuffer.wrap(bytes);
        return switch (opcode) {
            case LW -> buffer.getInt();
            case L_S -> Integer.toUnsignedLong(buffer.getInt());
            case LD, L_D -> buffer.getLong();
            default -> throw new IllegalArgumentException("Expected load opcode");
        };
    }
}
