package org.sky.service.repository;

import org.sky.service.exception.DataAccessException;
import org.sky.service.exception.DuplicateSubscriptionException;
import org.sky.service.model.CorporateTent;
import org.sky.service.model.PromoCode;
import org.sky.service.model.Rental;
import org.sky.service.model.SleepingBag;
import org.sky.service.model.Tent;
import org.sky.service.model.UserTent;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

public class TentRepository {
    public static final String LOCAL_JDBC_URL = "jdbc:h2:./data/camping_store_db";

    private final String jdbcUrl;

    public TentRepository(String jdbcUrl) {
        this.jdbcUrl = jdbcUrl;
    }

    private Connection openConnection() throws SQLException {
        return DriverManager.getConnection(jdbcUrl, "sa", "");
    }

    // При каждом запуске можно прогнать ту же схему: существующие таблицы останутся.
    public void initDatabase() {
        try (InputStream input = TentRepository.class.getResourceAsStream("/schema.sql")) {
            if (input == null) {
                throw new IOException("Файл schema.sql не найден");
            }
            String script = new String(input.readAllBytes(), StandardCharsets.UTF_8);
            try (Connection connection = openConnection()) {
                for (String query : script.split(";")) {
                    if (!query.isBlank()) {
                        try (PreparedStatement statement = connection.prepareStatement(query)) {
                            statement.execute();
                        }
                    }
                }
            }
        } catch (IOException | SQLException e) {
            throw new DataAccessException("Не удалось создать таблицы H2", e);
        }
    }

    // Если какой-то спальник не запишется, откатываем и спальники, и саму аренду.
    public void save(Rental rental) throws DuplicateSubscriptionException {
        try (Connection connection = openConnection()) {
            connection.setAutoCommit(false);
            try {
                insertRental(connection, rental);
                insertBags(connection, rental);
                connection.commit();
            } catch (SQLException | DuplicateSubscriptionException | RuntimeException e) {
                try {
                    connection.rollback();
                } catch (SQLException rollbackError) {
                    e.addSuppressed(rollbackError);
                }
                throw e;
            }
        } catch (SQLException e) {
            throw new DataAccessException("Не удалось сохранить аренду для " + rental.email(), e);
        }
    }

    private void insertRental(Connection connection, Rental rental)
            throws SQLException, DuplicateSubscriptionException {
        String sql = """
                INSERT INTO rentals (email, phone, customer_name, rental_type, tent_size,
                    base_price, tents_count, promo_code, promo_discount, promo_expiration)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """;
        Tent tent = rental.tent();
        PromoCode promo = tent.getAppliedPromo();
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, rental.email());
            statement.setString(2, rental.phone());
            statement.setString(3, tent.getName());
            statement.setString(5, tent.getSize());
            statement.setDouble(6, tent.getBasePrice());
            if (tent instanceof CorporateTent corporateTent) {
                statement.setString(4, "CORPORATE");
                statement.setInt(7, corporateTent.getTentsCount());
            } else {
                statement.setString(4, "USER");
                statement.setInt(7, 1);
            }
            if (promo == null) {
                statement.setNull(8, Types.VARCHAR);
                statement.setNull(9, Types.DOUBLE);
                statement.setNull(10, Types.DATE);
            } else {
                statement.setString(8, promo.getCode());
                statement.setDouble(9, promo.getDiscountPercent());
                statement.setObject(10, promo.getExpirationDate(), Types.DATE);
            }

            try {
                statement.executeUpdate();
            } catch (SQLException e) {
                // Первичный ключ проверяет дубликаты даже при одновременной регистрации.
                if ("23505".equals(e.getSQLState())) {
                    throw new DuplicateSubscriptionException(
                            "Клиент с Email " + rental.email() + " уже зарегистрирован.");
                }
                throw e;
            }
        }
    }

    private void insertBags(Connection connection, Rental rental) throws SQLException {
        String sql = "INSERT INTO rental_bags (rental_email, bag_name, bag_price) VALUES (?, ?, ?)";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            for (SleepingBag bag : rental.tent().getAppliedBags()) {
                statement.setString(1, rental.email());
                statement.setString(2, bag.getName());
                statement.setDouble(3, bag.getBasePrice());
                statement.addBatch();
            }
            statement.executeBatch();
        }
    }

    public Rental findByEmail(String email) {
        String sql = "SELECT * FROM rentals WHERE email = ?";
        try (Connection connection = openConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, email);
            try (ResultSet rows = statement.executeQuery()) {
                return rows.next() ? readRental(connection, rows) : null;
            }
        } catch (SQLException e) {
            throw new DataAccessException("Не удалось найти аренду по email " + email, e);
        }
    }

    public List<Rental> findAll() {
        String sql = "SELECT * FROM rentals ORDER BY email";
        List<Rental> rentals = new ArrayList<>();
        try (Connection connection = openConnection();
             PreparedStatement statement = connection.prepareStatement(sql);
             ResultSet rows = statement.executeQuery()) {
            while (rows.next()) {
                rentals.add(readRental(connection, rows));
            }
            return rentals;
        } catch (SQLException e) {
            throw new DataAccessException("Не удалось загрузить список аренд", e);
        }
    }

    // Из строки таблицы собираем нужный класс палатки, затем дочитываем её спальники.
    private Rental readRental(Connection connection, ResultSet row) throws SQLException {
        String email = row.getString("email");
        String name = row.getString("customer_name");
        String size = row.getString("tent_size");
        double basePrice = row.getDouble("base_price");
        Tent tent = "CORPORATE".equals(row.getString("rental_type"))
                ? new CorporateTent(name, basePrice, size, row.getInt("tents_count"))
                : new UserTent(name, basePrice, size);

        String promoCode = row.getString("promo_code");
        if (promoCode != null) {
            tent.setAppliedPromo(new PromoCode(promoCode, row.getDouble("promo_discount"),
                    row.getObject("promo_expiration", LocalDate.class)));
        }

        String sql = "SELECT bag_name, bag_price FROM rental_bags WHERE rental_email = ? ORDER BY id";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, email);
            try (ResultSet bags = statement.executeQuery()) {
                while (bags.next()) {
                    tent.addBag(new SleepingBag(bags.getString("bag_name"), bags.getDouble("bag_price")));
                }
            }
        }
        return new Rental(email, row.getString("phone"), tent, row.getBoolean("paid"));
    }

    public double getBalance(String email) {
        String sql = "SELECT balance FROM rentals WHERE email = ?";
        try (Connection connection = openConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, email);
            try (ResultSet rows = statement.executeQuery()) {
                return rows.next() ? rows.getDouble("balance") : 0.0;
            }
        } catch (SQLException e) {
            throw new DataAccessException("Не удалось прочитать баланс для " + email, e);
        }
    }

    public boolean credit(String email, double amount) {
        String sql = "UPDATE rentals SET balance = balance + ? WHERE email = ?";
        try (Connection connection = openConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setDouble(1, amount);
            statement.setString(2, email);
            return statement.executeUpdate() == 1;
        } catch (SQLException e) {
            throw new DataAccessException("Не удалось пополнить баланс для " + email, e);
        }
    }

    public boolean debit(String email, double amount) {
        // Ставим статус только вместе с успешным списанием. При нехватке денег строка не меняется.
        String sql = "UPDATE rentals SET balance = balance - ?, paid = TRUE WHERE email = ? AND balance >= ?";
        try (Connection connection = openConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setDouble(1, amount);
            statement.setString(2, email);
            statement.setDouble(3, amount);
            return statement.executeUpdate() == 1;
        } catch (SQLException e) {
            throw new DataAccessException("Не удалось списать оплату для " + email, e);
        }
    }
}
