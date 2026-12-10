package org.sky.service.ui;

import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.sky.service.billing.CampingStore;
import org.sky.service.model.Rental;
import org.sky.service.repository.TentRepository;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

// Запуск на рабочем столе: mvn test -Djavafx.tests=true
@EnabledIfSystemProperty(named = "javafx.tests", matches = "true")
class MainControllerTest {
    private static final String EMAIL = "ui@example.test";

    @BeforeAll
    static void startJavaFx() throws Exception {
        CompletableFuture<Void> started = new CompletableFuture<>();
        Platform.startup(() -> {
            Platform.setImplicitExit(false);
            started.complete(null);
        });
        started.get(15, TimeUnit.SECONDS);
    }

    @AfterAll
    static void stopJavaFx() {
        Platform.exit();
    }

    @Test
    void registrationUpdatesTableAndForecast() throws Exception {
        onJavaFx((stage, scene, repository) -> {
            fillForm(scene, "ошибка");
            assertTrue(clickWithAlert(stage, scene, "registerButton").contains("должна быть числом"));
            assertTrue(table(scene).getItems().isEmpty());

            fillForm(scene, "2000");
            button(scene, "registerButton").fire();
            assertEquals(9, table(scene).getColumns().size());
            assertEquals(1, table(scene).getItems().size());
            assertFalse(rental(scene).paid());
            assertEquals(2400, rental(scene).tent().calculateFinalPrice());
            assertTrue(((Label) scene.lookup("#clientCountLabel")).getText().endsWith("1"));
            assertTrue(((Label) scene.lookup("#forecastLabel")).getText().contains("400,00"));
            assertEquals("", field(scene, "emailField").getText());
        });
    }

    @Test
    void paymentUpdatesStatusAndBalance() throws Exception {
        onJavaFx((stage, scene, repository) -> {
            fillForm(scene, "2000");
            button(scene, "registerButton").fire();

            assertTrue(clickWithAlert(stage, scene, "payButton").contains("Недостаточно средств"));
            assertFalse(rental(scene).paid());
            field(scene, "depositField").setText("5000");
            assertTrue(clickWithAlert(stage, scene, "depositButton").contains("Зачислено"));
            assertFalse(rental(scene).paid());

            assertTrue(clickWithAlert(stage, scene, "payButton").contains("Списано"));
            assertTrue(rental(scene).paid());
            assertEquals(Boolean.TRUE, table(scene).getColumns().get(8).getCellData(0));
            assertEquals(2600, repository.getBalance(EMAIL));

            // Открываем форму заново и проверяем, что статус перечитан из H2.
            FXMLLoader reopened = new FXMLLoader(getClass().getResource("/view/main_view.fxml"));
            Scene next = new Scene(reopened.load());
            stage.setScene(next);
            MainController controller = reopened.getController();
            controller.setStore(new CampingStore((message, recipient) -> {}, repository));
            assertTrue(rental(next).paid());
        });
    }

    private void onJavaFx(Scenario scenario) throws Exception {
        CompletableFuture<Void> done = new CompletableFuture<>();
        Platform.runLater(() -> {
            Stage stage = new Stage();
            try {
                TentRepository repository = new TentRepository(
                        "jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
                repository.initDatabase();
                FXMLLoader loader = new FXMLLoader(getClass().getResource("/view/main_view.fxml"));
                Scene scene = new Scene(loader.load(), 1180, 760);
                stage.setScene(scene);
                stage.show();
                MainController controller = loader.getController();
                controller.setStore(new CampingStore((message, recipient) -> {}, repository));
                scenario.run(stage, scene, repository);
                done.complete(null);
            } catch (Throwable error) {
                done.completeExceptionally(error);
            } finally {
                stage.close();
            }
        });
        done.get(20, TimeUnit.SECONDS);
    }

    private static String clickWithAlert(Stage owner, Scene scene, String id) {
        String[] message = new String[1];
        Platform.runLater(() -> Window.getWindows().stream()
                .filter(window -> window != owner && window.isShowing())
                .map(window -> window.getScene().getRoot())
                .filter(DialogPane.class::isInstance)
                .map(DialogPane.class::cast)
                .findFirst()
                .ifPresent(dialog -> {
                    message[0] = dialog.getContentText();
                    ((Button) dialog.lookupButton(ButtonType.OK)).fire();
                }));
        button(scene, id).fire();
        assertNotNull(message[0], "Ожидается диалог JavaFX");
        return message[0];
    }

    private static void fillForm(Scene scene, String price) {
        field(scene, "emailField").setText(EMAIL);
        field(scene, "phoneField").setText("+79000000000");
        field(scene, "nameField").setText("Тестовая аренда");
        field(scene, "priceField").setText(price);
        ((CheckBox) scene.lookup("#summerBag")).setSelected(true);
    }

    private static TextField field(Scene scene, String id) {
        return (TextField) scene.lookup("#" + id);
    }

    private static Button button(Scene scene, String id) {
        return (Button) scene.lookup("#" + id);
    }

    private static TableView<?> table(Scene scene) {
        return (TableView<?>) scene.lookup("#rentalsTable");
    }

    private static Rental rental(Scene scene) {
        return (Rental) table(scene).getItems().get(0);
    }

    @FunctionalInterface
    private interface Scenario {
        void run(Stage stage, Scene scene, TentRepository repository) throws Exception;
    }
}
