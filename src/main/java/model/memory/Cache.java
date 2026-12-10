package model.memory;

import java.util.ArrayList;
import java.util.List;

public final class Cache {
    public record BlockView(int line, Long tag, List<Byte> bytes, long lastUsed) {
        public BlockView { bytes = List.copyOf(bytes); }
        public boolean valid() { return tag != null; }
    }

    static final class Block {
        long tag = -1;
        long lastUsed;
        final byte[] bytes;

        Block(int size) { bytes = new byte[size]; }
    }

    private final Block[] blocks;
    private long accessSequence;

    Cache(int size, int blockSize) {
        blocks = new Block[size / blockSize];
        for (int index = 0; index < blocks.length; index++) {
            blocks[index] = new Block(blockSize);
        }
    }

    Block find(long tag) {
        for (Block block : blocks) {
            if (block.tag == tag) {
                return block;
            }
        }
        return null;
    }

    Block fill(long tag, MainMemory memory) {
        Block victim = blocks[0];
        for (Block block : blocks) {
            if (block.tag == -1) {
                victim = block;
                break;
            }
            if (block.lastUsed < victim.lastUsed) {
                victim = block;
            }
        }
        long address = tag * victim.bytes.length;
        int length = (int) Math.min(victim.bytes.length, memory.size() - address);
        byte[] data = memory.read(address, length);
        java.util.Arrays.fill(victim.bytes, (byte) 0);
        System.arraycopy(data, 0, victim.bytes, 0, length);
        victim.tag = tag;
        return victim;
    }

    void touch(Block block) { block.lastUsed = ++accessSequence; }

    List<BlockView> snapshot() {
        var result = new ArrayList<BlockView>();
        for (int index = 0; index < blocks.length; index++) {
            Block block = blocks[index];
            var bytes = new ArrayList<Byte>();
            if (block.tag >= 0) {
                for (byte value : block.bytes) {
                    bytes.add(value);
                }
            }
            result.add(new BlockView(index, block.tag < 0 ? null : block.tag, bytes, block.lastUsed));
        }
        return List.copyOf(result);
    }
}
