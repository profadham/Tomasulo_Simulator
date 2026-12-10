package model.register;

import model.bus.BroadcastResult;
import model.bus.ProducerTag;

public final class Operand {
    private Long valueBits;
    private ProducerTag producer;

    private Operand(Long valueBits, ProducerTag producer) {
        this.valueBits = valueBits;
        this.producer = producer;
    }

    public static Operand ready(long value) { return new Operand(value, null); }
    public static Operand waiting(ProducerTag producer) { return new Operand(null, producer); }
    public boolean isReady() { return producer == null; }
    public Long valueBits() { return valueBits; }
    public ProducerTag producer() { return producer; }

    public void acceptResult(BroadcastResult result) {
        if (result.tag().equals(producer)) {
            valueBits = result.valueBits();
            producer = null;
        }
    }
}
