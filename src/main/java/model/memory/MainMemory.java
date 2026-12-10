package model.memory;

import java.util.Arrays;

public final class MainMemory {
    private final byte[] data;

    public MainMemory(int size) { data = new byte[size]; }
    public int size() { return data.length; }

    public void validateRange(long address, int size) {
        if (size <= 0 || address < 0 || address > data.length - (long) size) {
            throw new IllegalArgumentException("Memory range out of bounds: " + address + " (" + size + " bytes)");
        }
    }

    public byte[] read(long address, int size) {
        validateRange(address, size);
        return Arrays.copyOfRange(data, (int) address, (int) address + size);
    }

    public void write(long address, byte[] bytes) {
        validateRange(address, bytes.length);
        System.arraycopy(bytes, 0, data, (int) address, bytes.length);
    }
}
