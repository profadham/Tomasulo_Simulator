package model.register;

import java.util.ArrayList;
import java.util.List;
import model.bus.BroadcastResult;
import model.bus.CommonDataBus;
import model.bus.ProducerTag;
import model.core.InitialState.RegisterValue;

public final class RegisterFile implements CommonDataBus.Listener {
    public record View(String name, long valueBits, ValueFormat format, ProducerTag qi) {}

    private static final class Register {
        private RegisterValue value;
        private ProducerTag qi;

        private Register(RegisterValue value) { this.value = value; }
    }

    private final RegisterRef.Kind kind;
    private final Register[] registers = new Register[32];

    public RegisterFile(RegisterRef.Kind kind) {
        this.kind = kind;
        RegisterValue initial = kind == RegisterRef.Kind.INTEGER
                ? RegisterValue.integer(0) : RegisterValue.doubleValue(0.0);
        for (int index = 0; index < registers.length; index++) {
            registers[index] = new Register(initial);
        }
    }

    public void write(int index, RegisterValue value) {
        if (!new RegisterRef(kind, index).isZero()) {
            registers[index].value = value;
        }
    }

    public Operand read(int index) {
        Register register = registers[index];
        return register.qi == null ? Operand.ready(register.value.bits()) : Operand.waiting(register.qi);
    }

    public void rename(int index, ProducerTag tag) {
        if (!new RegisterRef(kind, index).isZero()) {
            registers[index].qi = tag;
        }
    }

    @Override public void acceptResult(BroadcastResult result) {
        for (Register register : registers) {
            if (result.tag().equals(register.qi)) {
                register.value = new RegisterValue(result.valueBits(), result.format());
                register.qi = null;
            }
        }
    }

    public List<View> snapshot() {
        var view = new ArrayList<View>(registers.length);
        for (int index = 0; index < registers.length; index++) {
            Register register = registers[index];
            view.add(new View(new RegisterRef(kind, index).toString(),
                    register.value.bits(), register.value.format(), register.qi));
        }
        return List.copyOf(view);
    }
}
