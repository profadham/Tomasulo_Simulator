package model.execution;

import model.instruction.Opcode;
import model.register.ValueFormat;

/** Shared operation semantics and execution countdown for stations and the pipeline EX stage. */
public final class FunctionalUnit {
    private int remaining;
    private long result;

    public void start(Opcode opcode, long j, long k, int latency) {
        result = calculate(opcode, j, k);
        remaining = latency;
    }

    public boolean tick() { return --remaining == 0; }
    public int remaining() { return remaining; }
    public long result() { return result; }

    private static long calculate(Opcode opcode, long j, long k) {
        if (opcode.isSingle() && !opcode.isMemory()) {
            float a = Float.intBitsToFloat((int) j);
            float b = Float.intBitsToFloat((int) k);
            float result = switch (opcode) {
                case ADD_S -> a + b;
                case SUB_S -> a - b;
                case MUL_S -> a * b;
                case DIV_S -> a / b;
                default -> throw new IllegalArgumentException("Not a single-precision arithmetic operation");
            };
            return ValueFormat.singleBits(result);
        }
        double a = Double.longBitsToDouble(j);
        double b = Double.longBitsToDouble(k);
        return switch (opcode) {
            case ADD_D -> Double.doubleToRawLongBits(a + b);
            case SUB_D -> Double.doubleToRawLongBits(a - b);
            case MUL_D -> Double.doubleToRawLongBits(a * b);
            case DIV_D -> Double.doubleToRawLongBits(a / b);
            case ADDI -> j + k;
            case SUBI -> j - k;
            case BEQ -> j == k ? 1 : 0;
            case BNE, BNEZ -> j != k ? 1 : 0;
            case LW, LD, L_S, L_D, SW, SD, S_S, S_D -> AddressUnit.calculate(j, k);
            default -> throw new IllegalArgumentException("Unsupported operation " + opcode);
        };
    }
}
