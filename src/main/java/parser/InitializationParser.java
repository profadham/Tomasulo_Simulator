package parser;

import java.util.LinkedHashMap;
import java.util.Locale;
import model.core.InitialState;
import model.core.InitialState.RegisterValue;
import model.memory.MemoryUnit;
import model.register.RegisterRef;
import model.register.RegisterRef.Kind;

public final class InitializationParser {
    public InitialState parse(String text) {
        var registers = new LinkedHashMap<RegisterRef, RegisterValue>();
        var memory = new LinkedHashMap<Long, Byte>();
        String[] lines = text.replaceFirst("^\\uFEFF", "").split("\\R");
        for (int index = 0; index < lines.length; index++) {
            String line = lines[index].split("[;#]|//", 2)[0].strip();
            if (line.isEmpty()) {
                continue;
            }
            String[] tokens = line.split("\\s+");
            try {
                if (tokens.length != 3) {
                    throw new IllegalArgumentException("Expected location, type and value");
                }
                String location = tokens[0].toUpperCase(Locale.ROOT);
                String type = tokens[1].toLowerCase(Locale.ROOT);
                if (location.startsWith("@")) {
                    long address = MIPSParser.parseNumber(location.substring(1));
                    int width = switch (type) {
                        case "byte" -> 1;
                        case "word", "float" -> 4;
                        case "long", "double" -> 8;
                        default -> throw new IllegalArgumentException("Unknown memory type " + type);
                    };
                    long bits = (type.equals("byte") || type.equals("word"))
                            ? MIPSParser.parseNumber(tokens[2]) : value(type, tokens[2]).bits();
                    for (byte data : MemoryUnit.encode(bits, width)) {
                        memory.put(address, data);
                        address = Math.addExact(address, 1);
                    }
                } else {
                    if (!location.matches("[RF](?:[0-9]|[12][0-9]|3[01])")) {
                        throw new IllegalArgumentException("Expected R0–R31, F0–F31 or @address");
                    }
                    Kind kind = location.startsWith("R") ? Kind.INTEGER : Kind.FP;
                    var ref = new RegisterRef(kind, Integer.parseInt(location.substring(1)));
                    RegisterValue initial = value(type, tokens[2]);
                    if ((kind == Kind.INTEGER) != (type.equals("long"))) {
                        throw new IllegalArgumentException("R registers use long, F registers use float or double");
                    }
                    registers.put(ref, initial);
                }
            } catch (IllegalArgumentException | ArithmeticException error) {
                throw new IllegalArgumentException("Initialization line " + (index + 1) + ": " + error.getMessage(), error);
            }
        }
        return new InitialState(registers, memory);
    }

    private RegisterValue value(String type, String value) {
        return switch (type) {
            case "long" -> RegisterValue.integer(MIPSParser.parseNumber(value));
            case "float" -> RegisterValue.single(Float.parseFloat(value));
            case "double" -> RegisterValue.doubleValue(Double.parseDouble(value));
            default -> throw new IllegalArgumentException("Unknown register type " + type);
        };
    }
}
