package org.sky.service.web;

import com.fasterxml.jackson.core.JsonProcessingException;
import io.javalin.http.BadRequestResponse;
import io.javalin.http.Context;
import org.sky.service.billing.CampingStore;
import org.sky.service.exception.InvalidSubscriptionException;
import org.sky.service.model.CorporateTent;
import org.sky.service.model.SleepingBag;
import org.sky.service.model.Tent;
import org.sky.service.model.UserTent;
import org.sky.service.web.dto.CreateRentalRequest;
import org.sky.service.web.dto.DepositRequest;
import org.sky.service.web.dto.PaymentRequest;
import org.sky.service.web.dto.RentalResponse;

import java.util.Locale;
import java.util.Map;
import java.util.Set;

public class RentalController {
    private static final Set<String> SIZES = Set.of("2-person", "4-person", "CampingTent");

    private final CampingStore store;

    public RentalController(CampingStore store) {
        this.store = store;
    }

    public void getAll(Context ctx) {
        ctx.json(store.getRentals().stream().map(RentalResponse::from).toList());
    }

    public void getVip(Context ctx) {
        String minParam = ctx.queryParam("min");
        double min = 1000.0;
        if (minParam != null && !minParam.isBlank()) {
            try {
                min = Double.parseDouble(minParam);
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("Параметр min должен быть числом.");
            }
            if (!Double.isFinite(min) || min < 0) {
                throw new IllegalArgumentException("Параметр min должен быть конечным неотрицательным числом.");
            }
        }
        ctx.json(store.findVipRentals(min).stream().map(RentalResponse::from).toList());
    }

    // Читаем JSON, собираем модель и передаём её в тот же сервис, что и из JavaFX.
    public void create(Context ctx) throws Exception {
        CreateRentalRequest request = readBody(ctx, CreateRentalRequest.class);
        String email = readEmail(request.email());
        if (request.phone() == null || request.phone().isBlank()) {
            throw new InvalidSubscriptionException("Укажите телефон клиента.");
        }
        if (request.size() == null || !SIZES.contains(request.size())) {
            throw new InvalidSubscriptionException("Ожидается размер 2-person, 4-person или CampingTent.");
        }

        Tent tent;
        if ("USER".equalsIgnoreCase(request.type())) {
            tent = new UserTent(request.name(), request.basePrice(), request.size());
        } else if ("CORPORATE".equalsIgnoreCase(request.type())) {
            tent = new CorporateTent(request.name(), request.basePrice(), request.size(), request.tentsCount());
        } else {
            throw new InvalidSubscriptionException("Поле type должно содержать USER или CORPORATE.");
        }
        if (request.bags() != null) {
            for (CreateRentalRequest.Bag bag : request.bags()) {
                if (bag == null) {
                    throw new InvalidSubscriptionException("Укажите название и цену каждого спальника.");
                }
                tent.addBag(new SleepingBag(bag.name(), bag.price()));
            }
        }

        store.registerTent(email, request.phone().trim(), tent);
        ctx.status(201).json(Map.of("message", "Аренда зарегистрирована", "email", email,
                "totalPrice", tent.calculateFinalPrice()));
    }

    public void pay(Context ctx) throws Exception {
        PaymentRequest request = readBody(ctx, PaymentRequest.class);
        String email = readEmail(request.email());
        double amount = store.processPaymentByEmail(email);
        ctx.json(Map.of("status", "PAID", "message", "Оплата проведена", "email", email, "amount", amount));
    }

    public void deposit(Context ctx) throws Exception {
        DepositRequest request = readBody(ctx, DepositRequest.class);
        String email = readEmail(request.email());
        store.addFunds(email, request.amount());
        ctx.json(Map.of("message", "Баланс пополнен", "email", email, "amount", request.amount()));
    }

    private static <T> T readBody(Context ctx, Class<T> type) {
        T body;
        try {
            body = ctx.bodyAsClass(type);
        } catch (Exception e) {
            if (e instanceof JsonProcessingException) {
                throw new BadRequestResponse("Не удалось прочитать JSON. Проверьте поля и синтаксис.");
            }
            throw e;
        }
        if (body == null) {
            throw new BadRequestResponse("В теле запроса ожидается объект JSON.");
        }
        return body;
    }

    private static String readEmail(String email) {
        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException("Укажите email клиента.");
        }
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
