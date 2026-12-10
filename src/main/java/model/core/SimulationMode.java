package model.core;

public enum SimulationMode {
    TOMASULO("Tomasulo"), REGULAR_PIPELINE("Regular pipeline");

    private final String label;

    SimulationMode(String label) { this.label = label; }

    @Override public String toString() { return label; }
}
