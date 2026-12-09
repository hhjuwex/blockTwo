package org.sky.service;

import net.datafaker.Faker;
import org.sky.service.billing.CampingStore;
import org.sky.service.exception.DataAccessException;
import org.sky.service.exception.DuplicateSubscriptionException;
import org.sky.service.exception.InsufficientFundsException;
import org.sky.service.exception.InvalidEmailException;
import org.sky.service.exception.InvalidSubscriptionException;
import org.sky.service.exception.PromoCodeExpiredException;
import org.sky.service.exception.SubscriptionNotFoundException;
import org.sky.service.model.CorporateTent;
import org.sky.service.model.PromoCode;
import org.sky.service.model.Rental;
import org.sky.service.model.SleepingBag;
import org.sky.service.model.Tent;
import org.sky.service.model.UserTent;
import org.sky.service.repository.TentRepository;
import org.sky.service.service.impl.EmailNotification;
import org.sky.service.service.impl.SmsNotification;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

public class Main {
    private static final String JDBC_URL = "jdbc:h2:./data/camping_store_db";
    private static final String EMPTY_BALANCE_EMAIL = "balance.demo@example.test";
    private static final String EXPIRED_PROMO_EMAIL = "promo.demo@example.test";

    public static void main(String[] args) {
        System.out.println("Аренда туристического снаряжения");
        try {
            TentRepository repository = new TentRepository(JDBC_URL);
            repository.initDatabase();
            CampingStore store = new CampingStore(new EmailNotification(), repository);
            List<String> flags = Arrays.asList(args);

            // Первый запуск с --seed наполняет базу. Без флага читаем то, что уже есть в файле.
            if (flags.contains("--seed") && store.getRentals().isEmpty()) {
                generateTestUsers(store, 50);
            } else {
                System.out.println("Читаем данные из файла H2 без генерации.");
            }

            printAnalytics(store);
            if (flags.contains("--demo-payments")) {
                demonstratePayments(store);
            }
        } catch (DataAccessException e) {
            System.err.println("[БД] " + e.getMessage());
            System.exit(1);
        }
    }

    private static void printAnalytics(CampingStore store) {
        System.out.println("\n--- АНАЛИТИКА STREAM API ---");
        System.out.println("Всего записей в базе: " + store.getRentals().size());
        System.out.printf("Прогнозируемая выручка: %.2f руб.%n", store.calculateTotalRevenue());
        System.out.println("Палаток размера 4-person: " + store.countBySize("4-person"));

        List<Tent> vipClients = store.findVipClients(10000.0);
        System.out.println("VIP-клиентов (чек > 10000 руб.): " + vipClients.size());
        vipClients.stream().limit(5).forEach(tent -> System.out.printf(
                "  * %s [%s] — %.2f руб. (услуг: %d)%n",
                tent.getName(), tent.getSize(), tent.calculateFinalPrice(), tent.getAppliedBags().size()
        ));

        System.out.println("\nРаспределение по размерам:");
        store.groupTentsBySize().forEach((size, tents) ->
                System.out.printf("  - Размер %s: %d шт.%n", size, tents.size()));
    }

    // Оплату запускаем отдельно, чтобы при обычном просмотре не списывать деньги.
    private static void demonstratePayments(CampingStore store) {
        List<Rental> rentals = store.getRentals();
        if (rentals.isEmpty()) {
            System.out.println("В базе пока нет клиентов. Запустите с --seed.");
            return;
        }

        System.out.println("\n=== ОПЛАТА И ОБРАБОТКА ИСКЛЮЧЕНИЙ ===");
        Rental first = rentals.get(0);
        for (String email : List.of(first.email(), "missing@example.test",
                EMPTY_BALANCE_EMAIL, EXPIRED_PROMO_EMAIL)) {
            try {
                store.processPaymentByEmail(email);
            } catch (SubscriptionNotFoundException | InsufficientFundsException | PromoCodeExpiredException e) {
                System.out.println("[Перехвачено] " + e.getMessage());
            }
        }

        try {
            store.registerTent(first.email(), first.phone(), new UserTent("Duplicate", 2000));
        } catch (DuplicateSubscriptionException e) {
            System.out.println("[Перехвачено] " + e.getMessage());
        }

        try {
            // Даже если палатка создана через Builder, отрицательную цену не запишем.
            Tent broken = UserTent.builder().name("Broken Tent").basePrice(-500).size("2-person").build();
            store.registerTent("broken@example.test", "+79000000000", broken);
        } catch (InvalidSubscriptionException | DuplicateSubscriptionException e) {
            System.out.println("[Перехвачено] " + e.getMessage());
        }

        try {
            store.registerTent("неверный-email", new UserTent("Small Tent", 2000));
        } catch (InvalidEmailException | DuplicateSubscriptionException e) {
            System.out.println("[Перехвачено] " + e.getMessage());
        }

        // Для примера читаем из базы оба контакта и отправляем напоминание нескольким клиентам.
        EmailNotification emailNotification = new EmailNotification();
        SmsNotification smsNotification = new SmsNotification();
        rentals.stream().filter(rental -> rental.phone() != null).limit(3).forEach(rental -> {
            String message = "Напоминание об аренде для " + rental.tent().getName();
            emailNotification.sendNotification(message, rental.email());
            smsNotification.sendNotification(message, rental.phone());
        });

        CampingStore.printGlobalStats();
    }

    // Метод-генератор тестовых клиентов с помощью библиотеки datafaker
    private static void generateTestUsers(CampingStore store, int count) {
        Faker faker = new Faker(new Locale("ru"));
        Faker emailFaker = new Faker();
        String[] sizes = {"2-person", "4-person", "CampingTent"};
        String[] bagNames = {"Warm Bag", "Summer Bag", "Ultra Light Bag", "Family Bag"};

        for (int i = 0; i < count; i++) {
            String email = i + "_" + emailFaker.internet().emailAddress();
            String phone = "+79" + faker.number().digits(9);
            String size = sizes[faker.random().nextInt(sizes.length)];
            double basePrice = faker.number().randomDouble(2, 1500, 6000);
            Tent tent;

            if (i % 5 == 0) {
                tent = new CorporateTent(faker.company().name(), basePrice, size,
                        faker.number().numberBetween(2, 10));
            } else {
                tent = new UserTent(faker.name().fullName(), basePrice, size);
                int bagsCount = faker.number().numberBetween(1, 4);
                for (int j = 0; j < bagsCount; j++) {
                    tent.addBag(new SleepingBag(
                            bagNames[faker.random().nextInt(bagNames.length)],
                            faker.number().numberBetween(300, 1200)));
                }
                if (faker.bool().bool()) {
                    tent.setAppliedPromo(new PromoCode("CAMP" + faker.number().digits(2),
                            faker.number().numberBetween(10, 30)));
                }
            }

            // Два контакта легко найти при показе ошибок оплаты.
            if (i == count - 2) {
                email = EXPIRED_PROMO_EMAIL;
                tent.setAppliedPromo(new PromoCode("OLD20", 20, LocalDate.now().minusDays(1)));
            }
            if (i == count - 1) {
                email = EMPTY_BALANCE_EMAIL;
            }

            try {
                store.registerTent(email, phone, tent);
                if (i < count - 1) {
                    store.addFunds(email, tent.calculateFinalPrice()
                            + faker.number().numberBetween(5000, 100000));
                }
            } catch (DuplicateSubscriptionException | SubscriptionNotFoundException e) {
                throw new IllegalStateException("Не удалось подготовить тестового клиента " + email, e);
            }
        }
        System.out.println("Сгенерировано клиентов: " + count);
    }
}
