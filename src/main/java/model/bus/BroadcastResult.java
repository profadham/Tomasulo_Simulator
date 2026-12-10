package model.bus;

import model.register.ValueFormat;

public record BroadcastResult(ProducerTag tag, long valueBits, ValueFormat format) {}
