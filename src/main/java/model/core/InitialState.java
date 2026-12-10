package model.core;

import java.util.Map;
import java.util.Objects;
import model.register.RegisterRef;
import model.register.ValueFormat;

public record InitialState(Map<RegisterRef, RegisterValue> registers, Map<Long, Byte> memoryBytes) {
    public InitialState {
        registers = Map.copyOf(registers);
        memoryBytes = Map.copyOf(memoryBytes);
        registers.forEach((ref, value) -> {
            if ((ref.kind() == RegisterRef.Kind.INTEGER) != (value.format() == ValueFormat.INTEGER)) {
                throw new IllegalArgumentException("Invalid value format for " + ref);
            }
        });
    }

    public static InitialState empty() { return new InitialState(Map.of(), Map.of()); }

    public record RegisterValue(long bits, ValueFormat format) {
        public RegisterValue {
            Objects.requireNonNull(format);
        }

        public static RegisterValue integer(long value) {
            return new RegisterValue(value, ValueFormat.INTEGER);
        }

        public static RegisterValue single(float value) {
            return new RegisterValue(ValueFormat.singleBits(value), ValueFormat.SINGLE);
        }

        public static RegisterValue doubleValue(double value) {
            return new RegisterValue(Double.doubleToRawLongBits(value), ValueFormat.DOUBLE);
        }
    }
}
