package model.instruction;

import model.station.StationType;
import static model.station.StationType.*;

public enum Opcode {
    ADD_D(FP_ADD), SUB_D(FP_ADD), MUL_D(FP_MUL), DIV_D(FP_MUL),
    ADD_S(FP_ADD), SUB_S(FP_ADD), MUL_S(FP_MUL), DIV_S(FP_MUL),
    ADDI(INTEGER), SUBI(INTEGER),
    LW(LOAD, 4), LD(LOAD, 8), L_S(LOAD, 4), L_D(LOAD, 8),
    SW(STORE, 4), SD(STORE, 8), S_S(STORE, 4), S_D(STORE, 8),
    BEQ(BRANCH), BNE(BRANCH), BNEZ(BRANCH);

    private final StationType stationType;
    private final int accessSize;

    Opcode(StationType stationType) {
        this(stationType, 0);
    }

    Opcode(StationType stationType, int accessSize) {
        this.stationType = stationType;
        this.accessSize = accessSize;
    }

    public String assembly() { return name().replace('_', '.'); }
    public StationType getStationType() { return stationType; }
    public int getAccessSize() { return accessSize; }
    public boolean isLoad() { return stationType == LOAD; }
    public boolean isStore() { return stationType == STORE; }
    public boolean isMemory() { return accessSize != 0; }
    public boolean isBranch() { return stationType == BRANCH; }
    public boolean writesRegister() { return !isStore() && !isBranch(); }
    public boolean isSingle() { return name().endsWith("_S"); }
    public boolean isFloatingPoint() { return name().contains("_"); }
}
