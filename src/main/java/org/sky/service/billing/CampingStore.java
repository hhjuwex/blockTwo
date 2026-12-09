package org.sky.service.billing;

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
import org.sky.service.repository.TentRepository;
import org.sky.service.service.NotificationService;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.DoubleAdder;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public class CampingStore {

    // Сервер может провести несколько оплат одновременно, поэтому счётчики атомарные.
    private static final AtomicInteger totalOrdersCount = new AtomicInteger();
    private static final DoubleAdder totalRevenue = new DoubleAdder();

    private static final Pattern EMAIL_PATTERN = Pattern.compile(
            "^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$"
    );

    private final TentRepository repository;
    private final NotificationService notificationService;
    private final Clock clock;

    public CampingStore(NotificationService notificationService, TentRepository repository) {
        this(notificationService, repository, Clock.systemDefaultZone());
    }

    CampingStore(NotificationService notificationService, TentRepository repository, Clock clock) {
        this.notificationService = notificationService;
        this.repository = repository;
        this.clock = clock;
    }

    // Регистрация клиента
    public void registerTent(String email, Tent tent)
            throws DuplicateSubscriptionException {
        registerTent(email, null, tent);
    }

    // Сначала проверяем данные клиента, только потом отдаём аренду в репозиторий.
    public void registerTent(String email, String phone, Tent tent)
            throws DuplicateSubscriptionException {
        String normalizedEmail = normalizeEmail(email);

        if (tent == null) {
            throw new IllegalArgumentException(
                    "Нельзя зарегистрировать пустую палатку."
            );
        }

        // Builder может создать объект в обход проверок обычного конструктора.
        if (tent.getName() == null || tent.getName().isBlank()
                || tent.getSize() == null || tent.getSize().isBlank()
                || !Double.isFinite(tent.getBasePrice()) || tent.getBasePrice() <= 0
                || (tent instanceof CorporateTent corporate && corporate.getTentsCount() < 1)) {
            throw new InvalidSubscriptionException("Проверьте имя, размер, цену и количество палаток.");
        }
        if (phone != null && !phone.matches("(?:\\+7|8)\\d{10}")) {
            throw new InvalidSubscriptionException("Некорректный телефон: " + phone);
        }
        for (SleepingBag bag : tent.getAppliedBags()) {
            if (bag.getName() == null || bag.getName().isBlank()
                    || !Double.isFinite(bag.getBasePrice()) || bag.getBasePrice() < 0) {
                throw new InvalidSubscriptionException("Проверьте название и цену спальника.");
            }
        }
        repository.save(new Rental(normalizedEmail, phone, tent));

        System.out.println(
                "Клиент зарегистрирован: " + normalizedEmail
        );
    }

    // Пополнение баланса клиента
    public void addFunds(String email, double amount)
            throws SubscriptionNotFoundException {

        String normalizedEmail = normalizeEmail(email);

        if (!Double.isFinite(amount) || amount <= 0) {
            throw new IllegalArgumentException(
                    "Сумма пополнения должна быть больше нуля."
            );
        }

        if (!repository.credit(normalizedEmail, amount)) {
            throw new SubscriptionNotFoundException(
                    "Клиент " + normalizedEmail
                            + " не зарегистрирован."
            );
        }
    }

    // Проведение оплаты по Email
    public double processPaymentByEmail(String email)
            throws SubscriptionNotFoundException,
            InsufficientFundsException, PromoCodeExpiredException {

        String normalizedEmail = normalizeEmail(email);

        Rental rental = repository.findByEmail(normalizedEmail);

        if (rental == null) {
            throw new SubscriptionNotFoundException(
                    "Пользователь с email " + normalizedEmail
                            + " не зарегистрирован в CampingStore."
            );
        }

        // Повторно считаем цену при оплате, чтобы проверить срок промокода на сегодня.
        Tent tent = rental.tent();
        double finalPrice = tent.calculatePaymentPrice(LocalDate.now(clock));

        if (!repository.debit(normalizedEmail, finalPrice)) {
            throw new InsufficientFundsException(
                    "Недостаточно средств! Баланс: " + repository.getBalance(normalizedEmail)
                            + ", требуется: " + finalPrice
            );
        }

        // Обновляем глобальную статистику
        totalRevenue.add(finalPrice);
        totalOrdersCount.incrementAndGet();

        System.out.printf(
                "Оплата прошла. Палатка: %s | Размер: %s | К оплате: %.2f%n",
                tent.getName(),
                tent.getSize(),
                finalPrice
        );

        // Выводим все дополнительные услуги
        for (SleepingBag bag : tent.getAppliedBags()) {
            System.out.printf(
                    "Добавлен спальный мешок: %s | Цена: %.2f%n",
                    bag.getName(),
                    bag.getBasePrice()
            );
        }

        String receipt = String.format(
                "Чек: аренда \"%s\" на сумму %.2f руб.",
                tent.getName(),
                finalPrice
        );

        notificationService.sendNotification(receipt, normalizedEmail);
        return finalPrice;
    }

    // Проверка и нормализация Email
    private String normalizeEmail(String email) {

        if (email == null
                || !EMAIL_PATTERN.matcher(email.trim()).matches()) {

            throw new InvalidEmailException(
                    "Некорректный Email: " + email
            );
        }

        return email.trim().toLowerCase(Locale.ROOT);
    }

    public double getBalance(String email) {
        String normalizedEmail = normalizeEmail(email);
        return repository.getBalance(normalizedEmail);
    }

    public List<Rental> getRentals() {
        return repository.findAll();
    }

    // Аналитика осталась на Stream API, список палаток берём из H2.
    private Stream<Tent> tents() {
        return getRentals().stream().map(Rental::tent);
    }

    // 1. Поиск VIP-клиентов с чеком выше заданной суммы
    public List<Tent> findVipClients(double minAmount) {
        return findVipRentals(minAmount).stream().map(Rental::tent).toList();
    }

    // Для веб-ответа нужны ещё контакты, поэтому фильтруем целые записи об аренде.
    public List<Rental> findVipRentals(double minAmount) {
        return getRentals().stream()
                .filter(rental -> rental.tent().calculateFinalPrice() > minAmount)
                .toList();
    }

    // 2. Прогнозируемая выручка по всей базе
    public double calculateTotalRevenue() {
        double total = tents()
                .mapToDouble(Tent::calculateFinalPrice)
                .sum();
        return Math.round(total * 100.0) / 100.0;
    }

    // 3. Подсчет количества палаток определенного размера
    public long countBySize(String size) {
        return tents()
                .filter(tent -> tent.getSize().equalsIgnoreCase(size))
                .count();
    }

    // 4. Группировка палаток по размерам (Collectors.groupingBy)
    public Map<String, List<Tent>> groupTentsBySize() {
        return tents()
                .collect(Collectors.groupingBy(Tent::getSize));
    }

    public static int getTotalOrdersCount() {
        return totalOrdersCount.get();
    }

    public static double getTotalRevenue() {
        return totalRevenue.sum();
    }

    public static void printGlobalStats() {

        System.out.println();
        System.out.println("==================================================");
        System.out.println("              ГЛОБАЛЬНАЯ СТАТИСТИКА");
        System.out.println("==================================================");
        System.out.println("Всего заказов: " + getTotalOrdersCount());
        System.out.println(
                "Выручка: " + Math.round(getTotalRevenue() * 100.0) / 100.0
        );
        System.out.println("==================================================");
    }
}
