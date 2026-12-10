package parser;

import model.instruction.Instruction;
import model.instruction.Instruction.*;
import model.instruction.InstructionMemory;
import model.instruction.Opcode;
import model.register.RegisterRef;
import model.register.RegisterRef.Kind;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

public final class MIPSParser {
    private static final RegisterRef ZERO_REGISTER = new RegisterRef(Kind.INTEGER, 0);
    private static final Pattern LABEL = Pattern.compile("^([a-zA-Z_][a-zA-Z_0-9]*)\\s*:\\s*");
    private static final Pattern ADDRESS = Pattern.compile("([^()]*)\\(\\s*([^()]+?)\\s*\\)");
    private static final Pattern COMMENT = Pattern.compile("//|;|#(?![+-]?\\d)");

    private record SourceLine(int number, String assembly) {}

    public InstructionMemory parse(Path path) throws IOException {
        return parse(Files.readString(path));
    }

    public InstructionMemory parse(String input) {
        var labels = new LinkedHashMap<String, Integer>();
        var lines = new ArrayList<SourceLine>();
        String[] source = input.replaceFirst("^\\uFEFF", "").split("\\R");
        for (int index = 0; index < source.length; index++) {
            String line = COMMENT.split(source[index], 2)[0].strip();
            var label = LABEL.matcher(line);
            while (label.find()) {
                String name = normalize(label.group(1));
                if (labels.putIfAbsent(name, lines.size() * 4) != null) {
                    throw new IllegalArgumentException("Line " + (index + 1) + ": duplicate label " + name);
                }
                line = line.substring(label.end());
                label = LABEL.matcher(line);
            }
            if (!line.isBlank()) {
                lines.add(new SourceLine(index + 1, line));
            }
        }

        var instructions = new ArrayList<Instruction>();
        for (SourceLine line : lines) {
            try {
                instructions.add(parseInstruction(line.assembly(), instructions.size() * 4, labels));
            } catch (IllegalArgumentException error) {
                throw new IllegalArgumentException("Line " + line.number() + ": " + error.getMessage(), error);
            }
        }
        return new InstructionMemory(instructions, labels);
    }

    private Instruction parseInstruction(String line, int pc, Map<String, Integer> labels) {
        String[] parts = line.split("\\s+", 2);
        Opcode opcode;
        try {
            opcode = Opcode.valueOf(normalize(parts[0]).replace('.', '_'));
        } catch (IllegalArgumentException error) {
            throw new IllegalArgumentException("Unsupported opcode " + parts[0]);
        }
        if (!opcode.assembly().equals(normalize(parts[0]))) {
            throw new IllegalArgumentException("Expected opcode " + opcode.assembly());
        }

        String[] operands = parts.length == 2 ? parts[1].split("\\s*,\\s*", -1) : new String[0];
        int expected = opcode.isMemory() || opcode == Opcode.BNEZ ? 2 : 3;
        if (operands.length != expected) {
            throw new IllegalArgumentException(opcode.assembly() + " expects " + expected + " comma-separated operands");
        }
        Kind kind = opcode.isFloatingPoint() ? Kind.FP : Kind.INTEGER;
        RegisterRef first = register(operands[0], kind);
        if (opcode.isMemory()) {
            var address = ADDRESS.matcher(operands[1].strip());
            if (!address.matches()) {
                throw new IllegalArgumentException("Expected offset(Rn)");
            }
            RegisterRef base = register(address.group(2), Kind.INTEGER);
            long offset = address.group(1).isBlank() ? 0 : parseNumber(address.group(1));
            return opcode.isLoad() ? new LoadInstruction(opcode, line, pc, first, base, offset)
                    : new StoreInstruction(opcode, line, pc, first, base, offset);
        }

        if (opcode.isBranch()) {
            String label = operands[expected - 1].strip();
            Integer target = labels.get(normalize(label));
            if (target == null) {
                throw new IllegalArgumentException("Unknown branch label " + label);
            }
            // BNEZ uses the same operand capture and hazard checks as BNE against R0.
            RegisterRef second = opcode == Opcode.BNEZ ? ZERO_REGISTER : register(operands[1], kind);
            return new BranchInstruction(opcode, line, pc, first, second, target);
        }
        RegisterRef second = register(operands[1], kind);
        return opcode.isFloatingPoint()
                ? new FPInstruction(opcode, line, pc, first, second, register(operands[2], kind))
                : new IntegerInstruction(opcode, line, pc, first, second, parseNumber(operands[2]));
    }

    private static RegisterRef register(String token, Kind kind) {
        String name = normalize(token.strip());
        String prefix = kind == Kind.INTEGER ? "R" : "F";
        if (!name.matches(prefix + "(?:[0-9]|[12][0-9]|3[01])")) {
            throw new IllegalArgumentException("Expected " + prefix + "0–" + prefix + "31, got " + token);
        }
        return new RegisterRef(kind, Integer.parseInt(name.substring(1)));
    }

    public static long parseNumber(String token) {
        String number = token.strip().replaceFirst("^#", "");
        try {
            boolean negative = number.startsWith("-");
            int signLength = number.startsWith("+") || negative ? 1 : 0;
            if (number.regionMatches(true, signLength, "0x", 0, 2)) {
                String digits = number.substring(signLength + 2);
                if (!digits.matches("[0-9a-fA-F]+")) {
                    throw new NumberFormatException();
                }
                var magnitude = new java.math.BigInteger(digits, 16);
                return (negative ? magnitude.negate() : magnitude).longValueExact();
            }
            return Long.parseLong(number);
        } catch (ArithmeticException | NumberFormatException error) {
            throw new IllegalArgumentException("Invalid signed 64-bit number " + token);
        }
    }

    private static String normalize(String name) {
        return name.toUpperCase(Locale.ROOT);
    }
}
