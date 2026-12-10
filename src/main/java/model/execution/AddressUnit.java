package model.execution;

/** Computes a byte address from the captured integer base and signed displacement. */
public final class AddressUnit {
    private AddressUnit() {}

    public static long calculate(long base, long offset) {
        return Math.addExact(base, offset);
    }
}
