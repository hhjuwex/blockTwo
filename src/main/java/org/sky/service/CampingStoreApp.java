package org.sky.service;

import javafx.application.Application;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.stage.Stage;
import org.sky.service.billing.CampingStore;
import org.sky.service.exception.DataAccessException;
import org.sky.service.repository.TentRepository;
import org.sky.service.service.impl.EmailNotification;
import org.sky.service.ui.MainController;

public class CampingStoreApp extends Application {
    @Override
    public void start(Stage stage) throws Exception {
        // Окно открывает ту же базу, которую заполняли из консоли в первой части.
        CampingStore store;
        try {
            TentRepository repository = new TentRepository(TentRepository.LOCAL_JDBC_URL);
            repository.initDatabase();
            store = new CampingStore(new EmailNotification(), repository);
        } catch (DataAccessException e) {
            Alert alert = new Alert(Alert.AlertType.ERROR, e.getMessage());
            alert.setTitle("Ошибка базы данных");
            alert.setHeaderText(null);
            alert.showAndWait();
            return;
        }

        FXMLLoader loader = new FXMLLoader(CampingStoreApp.class.getResource("/view/main_view.fxml"));
        Parent root = loader.load();
        MainController controller = loader.getController();

        stage.setTitle("CampingStore — управление арендой");
        stage.setMinWidth(1040);
        stage.setMinHeight(700);
        stage.setScene(new Scene(root, 1180, 760));
        stage.show();
        controller.setStore(store);
    }

    public static void main(String[] args) {
        launch(args);
    }
}
