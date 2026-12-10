package controller;

import java.io.IOException;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.scene.control.*;
import javafx.stage.FileChooser;
import javafx.util.Duration;
import model.bus.ProducerTag;
import model.core.*;
import model.core.SimulationSnapshot.*;
import model.instruction.Instruction;
import model.instruction.InstructionMemory;
import model.memory.Cache;
import model.register.RegisterFile;
import parser.InitializationParser;
import parser.MIPSParser;
import simulator.LoopDemo;

public final class SimulatorController {
    @FXML private Label cycleLabel;
    @FXML private Label pcLabel;
    @FXML private Label completedLabel;
    @FXML private Label cpiLabel;
    @FXML private Label programLabel;
    @FXML private Label speedLabel;
    @FXML private Label cdbDetail;
    @FXML private Label memoryStatus;
    @FXML private Label branchStatus;
    @FXML private Label branchResult;
    @FXML private Label statusLabel;
    @FXML private Label busLabel;
    @FXML private Button exampleButton;
    @FXML private Button settingsButton;
    @FXML private Button startButton;
    @FXML private Button nextButton;
    @FXML private Button runButton;
    @FXML private Button pauseButton;
    @FXML private Button resetButton;
    @FXML private ComboBox<SimulationMode> modeChoice;
    @FXML private Slider speedSlider;
    @FXML private TabPane views;
    @FXML private Tab flowTab;
    @FXML private Tab stationTab;
    @FXML private Tab pipelineTab;
    @FXML private TableView<InstructionView> historyTable;
    @FXML private TableView<InstructionView> queueTable;
    @FXML private TableView<Instruction> programTable;
    @FXML private TableView<StationView> stationTable;
    @FXML private TableView<PipelineView> pipelineTable;
    @FXML private TableView<RegisterFile.View> integerTable;
    @FXML private TableView<RegisterFile.View> fpTable;
    @FXML private TableView<Cache.BlockView> cacheTable;
    @FXML private TableView<Map.Entry<Integer, Integer>> branchTable;
    @FXML private TextField memoryAddress;
    @FXML private Spinner<Integer> memoryCount;
    @FXML private TextArea memoryText;

    private static final HexFormat HEX = HexFormat.ofDelimiter(" ").withUpperCase();
    private final Processor processor = new Processor();
    private final MIPSParser parser = new MIPSParser();
    private final InitializationParser initializationParser = new InitializationParser();
    private SimulatorConfig config = SimulatorConfig.defaults();
    private String initialText = "";
    private Timeline timeline;
    private boolean running;

    @FXML private void initialize() {
        setupTables();
        memoryCount.setValueFactory(new SpinnerValueFactory.IntegerSpinnerValueFactory(1, 256, 32));
        memoryCount.valueProperty().addListener((property, before, after) -> inspectMemory());
        modeChoice.getItems().setAll(SimulationMode.values());
        modeChoice.setValue(config.mode());
        modeChoice.valueProperty().addListener((property, before, after) -> setMode(after));
        speedSlider.valueProperty().addListener((property, before, after) -> {
            updateSpeedLabel();
            if (running) {
                restartTimeline();
            }
        });
        updateSpeedLabel();
        refresh();
    }

    @FXML private void openProgram() {
        pause();
        var chooser = new FileChooser();
        chooser.setTitle("Open MIPS assembly");
        chooser.getExtensionFilters().addAll(
                new FileChooser.ExtensionFilter("Assembly or text", "*.asm", "*.s", "*.txt"),
                new FileChooser.ExtensionFilter("All files", "*.*"));
        var file = chooser.showOpenDialog(exampleButton.getScene().getWindow());
        if (file != null) {
            try {
                String setup = initialText.equals(LoopDemo.resource("loop.init")) ? "" : initialText;
                install(parser.parse(file.toPath()), setup, config);
                programLabel.setText(file.getName());
            } catch (IOException | IllegalArgumentException error) {
                message(error.getMessage(), true);
            }
        }
    }

    @FXML private void loadExample() {
        pause();
        try {
            install(parser.parse(LoopDemo.resource("loop.asm")), LoopDemo.resource("loop.init"), config);
            programLabel.setText("loop.asm · Assignment example");
        } catch (IOException | IllegalArgumentException error) {
            message(error.getMessage(), true);
        }
    }

    private void install(InstructionMemory program, String initialization, SimulatorConfig settings) {
        var initial = initializationParser.parse(initialization);
        processor.loadProgram(program, initial, settings);
        config = settings;
        initialText = initialization;
        programTable.getItems().setAll(program.instructions());
        memoryCount.getValueFactory().setValue(Math.min(32, settings.memorySize()));
        memoryAddress.setText("0");
        refresh();
    }

    @FXML private void configure() {
        pause();
        try {
            var loader = new FXMLLoader(getClass().getResource("/fxml/configuration.fxml"));
            var dialog = new Dialog<Void>();
            dialog.initOwner(settingsButton.getScene().getWindow());
            dialog.setTitle("Simulation configuration");
            var pane = dialog.getDialogPane();
            pane.setContent(loader.load());
            pane.getStylesheets().addAll(settingsButton.getScene().getStylesheets());
            pane.getStylesheets().add(getClass().getResource("/css/style.css").toExternalForm());
            pane.setPrefSize(850, 540);
            var apply = new ButtonType("Apply and Reset", ButtonBar.ButtonData.OK_DONE);
            pane.getButtonTypes().setAll(apply, ButtonType.CANCEL);
            ConfigurationController form = loader.getController();
            form.populate(config, initialText);
            pane.lookupButton(apply).addEventFilter(ActionEvent.ACTION, event -> {
                try {
                    install(processor.program(), form.initialization(), form.config(config.mode()));
                } catch (IllegalArgumentException error) {
                    form.showError(error.getMessage());
                    event.consume();
                }
            });
            dialog.showAndWait();
        } catch (IOException error) {
            message(error.getMessage(), true);
        }
    }

    private void setMode(SimulationMode mode) {
        if (mode != null && mode != config.mode()) {
            pause();
            processor.setMode(mode);
            config = config.withMode(mode);
            refresh();
        }
    }

    @FXML private void start() { reset(); }

    @FXML private void reset() {
        pause();
        processor.reset();
        refresh();
    }

    @FXML private void nextCycle() {
        try {
            processor.tick();
            if (processor.isFinished()) {
                pause();
            }
            refresh();
        } catch (IllegalStateException fault) {
            pause();
            refresh();
            message(fault.getMessage(), true);
        }
    }

    @FXML private void run() {
        running = true;
        restartTimeline();
        refresh();
    }

    @FXML public void pause() {
        running = false;
        if (timeline != null) {
            timeline.stop();
        }
        refresh();
    }

    private void restartTimeline() {
        if (timeline != null) {
            timeline.stop();
        }
        timeline = new Timeline(new KeyFrame(Duration.millis(1_000.0 / speedSlider.getValue()),
                event -> nextCycle()));
        timeline.setCycleCount(Timeline.INDEFINITE);
        timeline.play();
    }

    private void updateSpeedLabel() {
        speedLabel.setText(Math.round(speedSlider.getValue()) + " cycles/s");
    }

    private void refresh() {
        var state = processor.getSnapshot();
        cycleLabel.setText(Long.toString(state.cycle()));
        pcLabel.setText(pc(state.pc()));
        completedLabel.setText(Long.toString(state.completed()));
        cpiLabel.setText(state.completed() == 0 ? "—" : String.format(Locale.ROOT, "%.2f", state.cpi()));
        updateHistory(state.history());
        queueTable.getItems().setAll(state.queue());
        integerTable.getItems().setAll(state.integerRegisters());
        fpTable.getItems().setAll(state.fpRegisters());
        stationTable.getItems().setAll(state.stations());
        pipelineTable.getItems().setAll(state.pipeline());
        updateModeTabs(state.mode());

        boolean hasProgram = !processor.program().instructions().isEmpty();
        boolean canStep = hasProgram && !state.finished() && state.fault() == null && !running;
        startButton.setDisable(!hasProgram || running);
        nextButton.setDisable(!canStep);
        runButton.setDisable(!canStep);
        pauseButton.setDisable(!running);
        resetButton.setDisable(!hasProgram);
        String status = !hasProgram ? "Open an assembly file or load the example."
                : state.fault() != null ? "Fault at cycle " + state.cycle() + " · " + state.fault()
                : state.finished() ? "Finished · " + state.completed() + " correct-path instructions"
                : running ? "Running" : state.cycle() == 0 ? "Ready to step or run" : "Paused";
        message(status, state.fault() != null);

        var cdb = state.cdb();
        String bus = state.mode() == SimulationMode.REGULAR_PIPELINE ? "Write-back through MEM/WB"
                : cdb == null ? "CDB idle" : "CDB  " + tag(cdb.tag()) + " → " + cdb.format().display(cdb.valueBits());
        busLabel.setText(bus);
        cdbDetail.setText(bus);

        var memory = state.memory();
        cacheTable.getItems().setAll(memory.blocks());
        String port = memory.activeInstruction() == null ? "port idle"
                : "ID " + memory.activeInstruction() + " at " + pc(memory.segmentAddress())
                + " · " + (memory.hit() ? "hit" : "miss") + " · " + memory.remaining() + " cycles left";
        memoryStatus.setText("Data cache  ·  " + memory.hits() + " hits  ·  " + memory.misses() + " misses  ·  " + port);
        inspectMemory();
        updateBranches(state);
    }

    private void updateHistory(List<InstructionView> history) {
        var rows = historyTable.getItems();
        if (rows.size() > history.size()) {
            rows.setAll(history);
            return;
        }
        for (int index = 0; index < rows.size(); index++) {
            if (!rows.get(index).equals(history.get(index))) {
                rows.set(index, history.get(index));
            }
        }
        if (rows.size() < history.size()) {
            rows.addAll(history.subList(rows.size(), history.size()));
        }
    }

    private void updateModeTabs(SimulationMode mode) {
        boolean regular = mode == SimulationMode.REGULAR_PIPELINE;
        Tab unavailable = regular ? stationTab : pipelineTab;
        Tab available = regular ? pipelineTab : stationTab;
        available.setDisable(false);
        if (views.getSelectionModel().getSelectedItem() == unavailable) {
            views.getSelectionModel().select(available);
        }
        unavailable.setDisable(true);
    }

    private void updateBranches(SimulationSnapshot state) {
        var pending = state.branch();
        branchStatus.setText(pending == null ? "No unresolved branch" :
                "ID " + pending.id() + " at " + pc(pending.pc()) + " predicts " + outcome(pending.predictedTaken())
                + " → " + pc(pending.predictedPc()) + (pending.tentativeIds().isEmpty() ? ""
                : " · Tentative IDs " + pending.tentativeIds()));
        var resolution = state.lastBranch();
        branchResult.setText(resolution == null ? "No resolved branches" :
                "Last resolved: ID " + resolution.id() + " · predicted " + outcome(resolution.predictedTaken())
                + " · actual " + outcome(resolution.actualTaken()) + " · next PC " + pc(resolution.nextPc()));
        branchTable.getItems().setAll(state.branchCounters().entrySet().stream()
                .sorted(Map.Entry.comparingByKey()).toList());
    }

    @FXML private void inspectMemory() {
        try {
            long address = MIPSParser.parseNumber(memoryAddress.getText());
            byte[] bytes = processor.readMemory(address, memoryCount.getValue());
            var rows = new StringBuilder();
            for (int offset = 0; offset < bytes.length; offset += 16) {
                if (offset > 0) {
                    rows.append(System.lineSeparator());
                }
                rows.append(pc(address + offset)).append("   ")
                        .append(HEX.formatHex(bytes, offset, Math.min(bytes.length, offset + 16)));
            }
            String text = rows.toString();
            if (!text.equals(memoryText.getText())) {
                memoryText.setText(text);
            }
        } catch (IllegalArgumentException error) {
            memoryText.setText(error.getMessage());
        }
    }

    private void message(String text, boolean error) {
        statusLabel.setText(text);
        statusLabel.getStyleClass().remove("error");
        if (error) {
            statusLabel.getStyleClass().add("error");
        }
    }

    private void setupTables() {
        setupInstructions();
        setupHardware();
        setupMemoryAndBranches();
    }

    private void setupInstructions() {
        historyTable.setPlaceholder(new Label("No instructions fetched"));
        historyTable.setRowFactory(table -> new TableRow<>() {
            @Override protected void updateItem(InstructionView row, boolean empty) {
                super.updateItem(row, empty);
                getStyleClass().removeAll("tentative", "flushed");
                if (!empty && row.status() == InstructionStatus.FLUSHED) {
                    getStyleClass().add("flushed");
                } else if (!empty && row.tentative()) {
                    getStyleClass().add("tentative");
                }
            }
        });
        col(historyTable, "ID", 43, InstructionView::id);
        col(historyTable, "PC", 60, row -> pc(row.pc()));
        col(historyTable, "Assembly", 165, InstructionView::assembly);
        col(historyTable, "Status", 139, row -> status(row.status()));
        col(historyTable, "Slot", 42, InstructionView::station);
        col(historyTable, "Fetch", 48, row -> cycle(row.fetchCycle()));
        col(historyTable, "Issue", 46, row -> cycle(row.issueCycle()));
        col(historyTable, "Active", 56, row -> cycle(row.activationCycle()));
        col(historyTable, "EX range", 70, row -> range(row.executionStart(), row.executionEnd()));
        col(historyTable, "MEM", 69, row -> range(row.memoryStart(), row.memoryEnd()));
        col(historyTable, "WB", 39, row -> cycle(row.writeCycle()));
        col(historyTable, "Done", 51, row -> cycle(row.completionCycle()));
        col(historyTable, "Flush", 48, row -> cycle(row.flushCycle()));
        col(historyTable, "Predicted", 77, row -> outcome(row.predictedTaken()));
        col(historyTable, "Actual", 68, row -> outcome(row.actualTaken()));

        programTable.setPlaceholder(new Label("No assembly loaded"));
        col(programTable, "PC", 65, row -> pc(row.address()));
        col(programTable, "Assembly", 240, Instruction::assembly);
        queueTable.setPlaceholder(new Label("Queue empty"));
        col(queueTable, "ID", 43, InstructionView::id);
        col(queueTable, "Assembly", 126, InstructionView::assembly);
        col(queueTable, "Status", 139, row -> status(row.status()));
    }

    private void setupHardware() {
        registerColumns(integerTable);
        registerColumns(fpTable);
        col(stationTable, "Tag", 58, StationView::tag);
        col(stationTable, "Group", 101, row -> row.group().name().replace('_', ' '));
        col(stationTable, "Busy", 56, row -> row.busy() ? "Yes" : "No");
        col(stationTable, "ID", 52, StationView::id);
        col(stationTable, "Op", 72, StationView::opcode);
        col(stationTable, "Vj (bits)", 160, row -> raw(row.vj()));
        col(stationTable, "Vk (bits)", 160, row -> raw(row.vk()));
        col(stationTable, "Qj", 85, row -> tag(row.qj()));
        col(stationTable, "Qk", 85, row -> tag(row.qk()));
        col(stationTable, "Address", 85, row -> row.address() == null ? "—" : pc(row.address()));
        col(stationTable, "Cycles left", 86, StationView::remaining);
        col(stationTable, "Phase", 154, row -> status(row.phase()));

        col(pipelineTable, "Latch", 82, PipelineView::latch);
        col(pipelineTable, "ID", 50, PipelineView::id);
        col(pipelineTable, "Assembly", 220, PipelineView::assembly);
        col(pipelineTable, "Status", 160, row -> status(row.status()));
        col(pipelineTable, "Vj (bits)", 155, row -> raw(row.vj()));
        col(pipelineTable, "Vk (bits)", 155, row -> raw(row.vk()));
        col(pipelineTable, "Address", 83, row -> row.address() == null ? "—" : pc(row.address()));
        col(pipelineTable, "Cycles left", 95, PipelineView::remaining);
    }

    private void registerColumns(TableView<RegisterFile.View> table) {
        col(table, "Register", 83, RegisterFile.View::name);
        col(table, "Value", 168, row -> row.format().display(row.valueBits()));
        col(table, "Format", 87, RegisterFile.View::format);
        col(table, "Raw bits", 166, row -> raw(row.valueBits()));
        col(table, "Qi", 90, row -> tag(row.qi()));
    }

    private void setupMemoryAndBranches() {
        col(cacheTable, "Line", 66, Cache.BlockView::line);
        col(cacheTable, "Valid", 67, row -> row.valid() ? "Yes" : "No");
        col(cacheTable, "Block tag", 90, Cache.BlockView::tag);
        col(cacheTable, "Last used", 96, Cache.BlockView::lastUsed);
        col(cacheTable, "Bytes in address order", 700, row -> {
            byte[] bytes = new byte[row.bytes().size()];
            for (int index = 0; index < bytes.length; index++) {
                bytes[index] = row.bytes().get(index);
            }
            return HEX.formatHex(bytes);
        });
        branchTable.setPlaceholder(new Label("No branch predictor entries"));
        col(branchTable, "Branch PC", 105, row -> pc(row.getKey()));
        col(branchTable, "Counter", 90, Map.Entry::getValue);
        col(branchTable, "State", 170, row -> switch (row.getValue()) {
            case 0 -> "Strongly not taken";
            case 1 -> "Weakly not taken";
            case 2 -> "Weakly taken";
            default -> "Strongly taken";
        });
    }

    private static <T> void col(TableView<T> table, String heading, int width, Function<T, ?> getter) {
        var column = new TableColumn<T, String>(heading);
        column.setPrefWidth(width);
        column.setSortable(false);
        column.setCellValueFactory(cell -> {
            Object value = getter.apply(cell.getValue());
            return new ReadOnlyStringWrapper(value == null ? "—" : value.toString());
        });
        table.getColumns().add(column);
    }

    private static String pc(long address) { return String.format(Locale.ROOT, "0x%04X", address); }
    private static String raw(Long bits) { return bits == null ? "—" : "0x" + HEX.toHexDigits(bits); }
    private static String cycle(long number) { return number < 0 ? "—" : Long.toString(number); }
    private static String range(long start, long end) {
        return start < 0 ? "—" : cycle(start) + "–" + cycle(end);
    }
    private static String tag(ProducerTag tag) { return tag == null ? "0" : tag.station() + " · " + tag.instructionId(); }
    private static String status(InstructionStatus state) {
        return switch (state) {
            case null -> "—";
            case WAITING_FOR_ADDRESS -> "Waiting for address";
            case MEMORY_RAW_HAZARD -> "Memory RAW hazard";
            case MEMORY_WAR_HAZARD -> "Memory WAR hazard";
            case MEMORY_WAW_HAZARD -> "Memory WAW hazard";
            default -> state.name().toLowerCase(Locale.ROOT).replace('_', ' ');
        };
    }
    private static String outcome(Boolean taken) { return taken == null ? "—" : taken ? "Taken" : "Not taken"; }
}
