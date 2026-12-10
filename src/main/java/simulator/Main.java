package simulator;

import controller.SimulatorController;
import javafx.application.Application;
import javafx.fxml.FXMLLoader;
import javafx.scene.Scene;
import javafx.stage.Stage;

public final class Main extends Application {
    @Override public void start(Stage stage) throws Exception {
        var loader = new FXMLLoader(Main.class.getResource("/fxml/dashboard.fxml"));
        stage.setScene(new Scene(loader.load(), 1430, 820));
        stage.setMinWidth(970);
        stage.setMinHeight(600);
        stage.setTitle("MIPS64 Tomasulo Simulator");
        SimulatorController controller = loader.getController();
        stage.setOnHidden(event -> controller.pause());
        stage.show();
    }

    public static void main(String[] args) { launch(args); }
}
