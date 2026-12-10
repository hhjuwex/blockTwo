package org.sky.service.ui;

import javafx.beans.property.ReadOnlyDoubleWrapper;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.scene.control.Alert;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import org.sky.service.billing.CampingStore;
import org.sky.service.exception.DataAccessException;
import org.sky.service.exception.DuplicateSubscriptionException;
import org.sky.service.exception.InsufficientFundsException;
import org.sky.service.exception.InvalidEmailException;
import org.sky.service.exception.InvalidSubscriptionException;
import org.sky.service.exception.PromoCodeExpiredException;
import org.sky.service.exception.SubscriptionNotFoundException;
import org.sky.service.model.CorporateTent;
import org.sky.service.model.Rental;
import org.sky.service.model.SleepingBag;
import org.sky.service.model.Tent;
import org.sky.service.model.UserTent;

import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

public class MainController {
    private static final String PERSONAL = "Личная";
    private static final String CORPORATE = "Корпоративная";

    @FXML private TableView<Rental> rentalsTable;
    @FXML private TableColumn<Rental, Void> indexColumn;
    @FXML private TableColumn<Rental, String> emailColumn;
    @FXML private TableColumn<Rental, String> phoneColumn;
    @FXML private TableColumn<Rental, String> nameColumn;
    @FXML private TableColumn<Rental, String> typeColumn;
    @FXML private TableColumn<Rental, String> sizeColumn;
    @FXML private TableColumn<Rental, Number> priceColumn;
    @FXML private TableColumn<Rental, String> bagsColumn;
    @FXML private TableColumn<Rental, Boolean> statusColumn;
    @FXML private Label clientCountLabel;
    @FXML private Label forecastLabel;

    @FXML private TextField emailField;
    @FXML private TextField phoneField;
    @FXML private TextField nameField;
    @FXML private TextField priceField;
    @FXML private ComboBox<String> typeField;
    @FXML private ComboBox<String> sizeField;
    @FXML private TextField tentsCountField;
    @FXML private CheckBox summerBag;
    @FXML private CheckBox warmBag;
    @FXML private CheckBox familyBag;

    @FXML private TextField paymentEmailField;
    @FXML private TextField depositField;

    private final ObservableList<Rental> rentals = FXCollections.observableArrayList();
    private CampingStore store;

    @FXML
    private void initialize() {
        // Каждая строка — аренда из базы. Цена берётся из модели, как в консоли.
        rentalsTable.setItems(rentals);
        rentalsTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        emailColumn.setCellValueFactory(cell -> new ReadOnlyStringWrapper(cell.getValue().email()));
        phoneColumn.setCellValueFactory(cell -> {
            String phone = cell.getValue().phone();
            return new ReadOnlyStringWrapper(phone == null ? "—" : phone);
        });
        nameColumn.setCellValueFactory(cell -> new ReadOnlyStringWrapper(cell.getValue().tent().getName()));
        typeColumn.setCellValueFactory(cell -> new ReadOnlyStringWrapper(
                cell.getValue().tent() instanceof CorporateTent ? CORPORATE : PERSONAL));
        sizeColumn.setCellValueFactory(cell -> new ReadOnlyStringWrapper(cell.getValue().tent().getSize()));
        priceColumn.setCellValueFactory(cell -> new ReadOnlyDoubleWrapper(
                cell.getValue().tent().calculateFinalPrice()));
        priceColumn.setCellFactory(column -> new TableCell<>() {
            @Override
            protected void updateItem(Number value, boolean empty) {
                super.updateItem(value, empty);
                setText(empty || value == null ? null : money(value.doubleValue()));
            }
        });
        bagsColumn.setCellValueFactory(cell -> new ReadOnlyStringWrapper(bagNames(cell.getValue().tent())));

        // Номер — это позиция в таблице. Статус приходит из базы вместе с арендой.
        indexColumn.setCellFactory(column -> new TableCell<>() {
            @Override
            protected void updateItem(Void value, boolean empty) {
                super.updateItem(value, empty);
                setText(empty ? null : Integer.toString(getIndex() + 1));
            }
        });
        statusColumn.setCellValueFactory(cell -> new ReadOnlyBooleanWrapper(cell.getValue().paid()).asObject());
        statusColumn.setCellFactory(column -> new TableCell<>() {
            @Override
            protected void updateItem(Boolean paid, boolean empty) {
                super.updateItem(paid, empty);
                if (empty || paid == null) {
                    setText(null);
                    setStyle("");
                    return;
                }
                setText(paid ? "Оплачено" : "Не оплачено");
                setStyle(paid ? "-fx-text-fill: #2e7d32; -fx-font-weight: bold;" : "-fx-text-fill: #c62828;");
            }
        });

        rentalsTable.getSelectionModel().selectedItemProperty().addListener((observable, previous, selected) -> {
            if (selected != null) {
                paymentEmailField.setText(selected.email());
            }
        });

        typeField.getItems().setAll(PERSONAL, CORPORATE);
        sizeField.getItems().setAll("2-person", "4-person", "CampingTent");
        typeField.getSelectionModel().selectFirst();
        sizeField.getSelectionModel().selectFirst();
        tentsCountField.disableProperty().bind(typeField.valueProperty().isNotEqualTo(CORPORATE));
    }

    public void setStore(CampingStore store) {
        this.store = store;
        refreshData();
    }

    @FXML
    private void handleRegister() {
        String email = emailField.getText().trim();
        try {
            Tent tent = createTent();
            store.registerTent(email, phoneField.getText().trim(), tent);
        } catch (NumberFormatException e) {
            showAlert(Alert.AlertType.WARNING, "Ошибка ввода",
                    "Базовая цена должна быть числом, а количество палаток — целым числом.");
            return;
        } catch (InvalidEmailException | InvalidSubscriptionException | IllegalArgumentException
                 | DuplicateSubscriptionException | DataAccessException e) {
            showAlert(Alert.AlertType.ERROR, "Не удалось зарегистрировать аренду", e.getMessage());
            return;
        }

        clearForm();
        refreshData();
        paymentEmailField.setText(email);
    }

    private Tent createTent() {
        String name = nameField.getText().trim();
        double price = parseAmount(priceField);
        String size = sizeField.getValue();
        Tent tent = CORPORATE.equals(typeField.getValue())
                ? new CorporateTent(name, price, size, Integer.parseInt(tentsCountField.getText().trim()))
                : new UserTent(name, price, size);

        if (summerBag.isSelected()) {
            tent.addBag(new SleepingBag("Летний спальник", 400));
        }
        if (warmBag.isSelected()) {
            tent.addBag(new SleepingBag("Зимний спальник", 900));
        }
        if (familyBag.isSelected()) {
            tent.addBag(new SleepingBag("Семейный спальник", 700));
        }
        return tent;
    }

    @FXML
    private void handleTopUp() {
        String email = paymentEmailField.getText().trim();
        double amount;
        try {
            amount = parseAmount(depositField);
            store.addFunds(email, amount);
        } catch (NumberFormatException e) {
            showAlert(Alert.AlertType.WARNING, "Ошибка ввода", "Введи сумму пополнения числом.");
            return;
        } catch (InvalidEmailException | IllegalArgumentException | SubscriptionNotFoundException
                 | DataAccessException e) {
            showAlert(Alert.AlertType.ERROR, "Не удалось пополнить баланс", e.getMessage());
            return;
        }

        depositField.clear();
        refreshData();
        showAlert(Alert.AlertType.INFORMATION, "Баланс пополнен", "Зачислено " + money(amount));
    }

    @FXML
    private void handlePay() {
        // Списание и чек остаются в CampingStore. Оттуда же берём сумму для окна.
        double charged;
        try {
            charged = store.processPaymentByEmail(paymentEmailField.getText().trim());
        } catch (InvalidEmailException | SubscriptionNotFoundException | InsufficientFundsException
                 | PromoCodeExpiredException | DataAccessException e) {
            showAlert(Alert.AlertType.ERROR, "Не удалось провести оплату", e.getMessage());
            return;
        }

        refreshData();
        showAlert(Alert.AlertType.INFORMATION, "Оплата прошла",
                "Списано " + money(charged) + ". Email-чек записан в журнал.");
    }

    private void refreshData() {
        try {
            List<Rental> loaded = store.getRentals();
            double forecast = store.calculateTotalRevenue();
            // setAll обновляет строки сразу, после него обновляем цифры над таблицей.
            rentals.setAll(loaded);
            clientCountLabel.setText("Активных клиентов: " + loaded.size());
            forecastLabel.setText("Прогнозируемая выручка: " + money(forecast));
        } catch (DataAccessException e) {
            showAlert(Alert.AlertType.ERROR, "Не удалось обновить таблицу", e.getMessage());
        }
    }

    private void clearForm() {
        emailField.clear();
        phoneField.clear();
        nameField.clear();
        priceField.clear();
        typeField.getSelectionModel().selectFirst();
        sizeField.getSelectionModel().selectFirst();
        tentsCountField.setText("1");
        summerBag.setSelected(false);
        warmBag.setSelected(false);
        familyBag.setSelected(false);
    }

    private String bagNames(Tent tent) {
        if (tent.getAppliedBags().isEmpty()) {
            return "—";
        }
        return tent.getAppliedBags().stream().map(SleepingBag::getName).collect(Collectors.joining(", "));
    }

    private double parseAmount(TextField field) {
        return Double.parseDouble(field.getText().trim().replace(',', '.'));
    }

    private String money(double value) {
        return String.format(Locale.forLanguageTag("ru-RU"), "%,.2f руб.", value);
    }

    private void showAlert(Alert.AlertType type, String title, String message) {
        Alert alert = new Alert(type);
        alert.initOwner(rentalsTable.getScene().getWindow());
        alert.setTitle(title);
        alert.setHeaderText(null);
        alert.setContentText(message);
        alert.showAndWait();
    }
}
