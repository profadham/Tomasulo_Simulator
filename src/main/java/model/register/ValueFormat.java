package model.register;

import model.instruction.Opcode;

public enum ValueFormat {
    INTEGER, SINGLE, DOUBLE;

    public static ValueFormat resultOf(Opcode opcode) {
        if (!opcode.isFloatingPoint()) {
            return INTEGER;
        }
        return opcode.isSingle() ? SINGLE : DOUBLE;
    }

    public static long singleBits(float value) {
        return Integer.toUnsignedLong(Float.floatToRawIntBits(value));
    }

    public String display(long bits) {
        return switch (this) {
            case INTEGER -> Long.toString(bits);
            case SINGLE -> Float.toString(Float.intBitsToFloat((int) bits));
            case DOUBLE -> Double.toString(Double.longBitsToDouble(bits));
        };
    }
}
