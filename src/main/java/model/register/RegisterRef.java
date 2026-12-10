package model.register;

public record RegisterRef(Kind kind, int index) {
    public enum Kind { INTEGER, FP }

    public RegisterRef {
        if (kind == null || index < 0 || index >= 32) {
            throw new IllegalArgumentException("Register index must be 0–31");
        }
    }

    public boolean isZero() {
        return kind == Kind.INTEGER && index == 0;
    }

    @Override
    public String toString() {
        return (kind == Kind.INTEGER ? "R" : "F") + index;
    }
}
