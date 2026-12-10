package controller;

import java.io.IOException;
import java.nio.file.Files;
import java.util.EnumMap;
import java.util.Map;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.stage.FileChooser;
import model.core.SimulationMode;
import model.core.SimulatorConfig;
import model.instruction.Opcode;
import model.station.StationType;

public final class ConfigurationController {
    private enum MemorySetting {
        CACHE("Cache bytes"), BLOCK("Block bytes"), HIT("Hit cycles"),
        MISS("Miss penalty"), MEMORY("Main memory bytes");

        final String label;
        MemorySetting(String label) { this.label = label; }
    }

    @FXML private GridPane latencyGrid;
    @FXML private GridPane stationGrid;
    @FXML private GridPane memoryGrid;
    @FXML private TextArea initialText;
    @FXML private Button initialFileButton;
    @FXML private Label errorLabel;

    private final EnumMap<Opcode, TextField> latencies = new EnumMap<>(Opcode.class);
    private final EnumMap<StationType, TextField> stations = new EnumMap<>(StationType.class);
    private final EnumMap<MemorySetting, TextField> memory = new EnumMap<>(MemorySetting.class);

    void populate(SimulatorConfig config, String initialization) {
        for (Opcode opcode : Opcode.values()) {
            latencies.put(opcode, add(latencyGrid, opcode.ordinal(), opcode.assembly(), config.getLatency(opcode)));
        }
        String[] groupNames = {"FP add/sub", "FP multiply/divide", "Integer ALU", "Branch", "Load", "Store"};
        for (StationType type : StationType.values()) {
            stations.put(type, add(stationGrid, type.ordinal(), groupNames[type.ordinal()],
                    config.stationSizes().get(type)));
        }
        var values = Map.of(MemorySetting.CACHE, config.cacheSize(), MemorySetting.BLOCK, config.cacheBlockSize(),
                MemorySetting.HIT, config.cacheHitLatency(), MemorySetting.MISS, config.cacheMissPenalty(),
                MemorySetting.MEMORY, config.memorySize());
        for (MemorySetting setting : MemorySetting.values()) {
            memory.put(setting, add(memoryGrid, setting.ordinal(), setting.label, values.get(setting)));
        }
        initialText.setText(initialization);
    }

    private TextField add(GridPane grid, int row, String name, int value) {
        var field = new TextField(Integer.toString(value));
        field.setPrefColumnCount(6);
        var label = new Label(name);
        label.setLabelFor(field);
        grid.addRow(row, label, field);
        return field;
    }

    SimulatorConfig config(SimulationMode mode) {
        var opcodeValues = new EnumMap<Opcode, Integer>(Opcode.class);
        latencies.forEach((opcode, field) -> opcodeValues.put(opcode, read(field, opcode.assembly())));
        var stationValues = new EnumMap<StationType, Integer>(StationType.class);
        stations.forEach((group, field) -> stationValues.put(group, read(field, group.toString())));
        var memoryValues = new EnumMap<MemorySetting, Integer>(MemorySetting.class);
        memory.forEach((setting, field) -> memoryValues.put(setting, read(field, setting.label)));
        return new SimulatorConfig(opcodeValues, stationValues, memoryValues.get(MemorySetting.CACHE),
                memoryValues.get(MemorySetting.BLOCK), memoryValues.get(MemorySetting.HIT),
                memoryValues.get(MemorySetting.MISS), memoryValues.get(MemorySetting.MEMORY), mode);
    }

    private int read(TextField field, String name) {
        try {
            return Integer.parseInt(field.getText().strip());
        } catch (NumberFormatException error) {
            throw new IllegalArgumentException(name + " must be an integer");
        }
    }

    String initialization() { return initialText.getText(); }
    void showError(String message) { errorLabel.setText(message); }

    @FXML private void loadInitialization() {
        var chooser = new FileChooser();
        chooser.setTitle("Open initial register and memory values");
        var file = chooser.showOpenDialog(initialFileButton.getScene().getWindow());
        if (file != null) {
            try {
                initialText.setText(Files.readString(file.toPath()));
                showError("");
            } catch (IOException error) {
                showError(error.getMessage());
            }
        }
    }
}
