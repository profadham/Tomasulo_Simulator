package model.station;

public enum StationType {
    FP_ADD("A"), FP_MUL("M"), INTEGER("I"), BRANCH("B"), LOAD("L"), STORE("S");

    private final String prefix;

    StationType(String prefix) {
        this.prefix = prefix;
    }

    public String prefix() {
        return prefix;
    }
}
