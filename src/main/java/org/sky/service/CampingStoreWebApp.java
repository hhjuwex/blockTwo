package org.sky.service;

import io.javalin.Javalin;
import io.javalin.http.BadRequestResponse;
import lombok.extern.slf4j.Slf4j;
import org.sky.service.billing.CampingStore;
import org.sky.service.exception.DataAccessException;
import org.sky.service.exception.DuplicateSubscriptionException;
import org.sky.service.exception.InsufficientFundsException;
import org.sky.service.exception.InvalidEmailException;
import org.sky.service.exception.InvalidPromoCodeException;
import org.sky.service.exception.InvalidSubscriptionException;
import org.sky.service.exception.PromoCodeExpiredException;
import org.sky.service.exception.SubscriptionNotFoundException;
import org.sky.service.repository.TentRepository;
import org.sky.service.service.impl.AsyncEmailNotification;
import org.sky.service.web.RentalController;

import java.util.Map;

@Slf4j
public class CampingStoreWebApp {
    public static void main(String[] args) {
        // Та же база, которую открывают консоль и окно JavaFX.
        TentRepository repository = new TentRepository(TentRepository.LOCAL_JDBC_URL);
        repository.initDatabase();
        AsyncEmailNotification notifications = new AsyncEmailNotification();
        Javalin app = createApp(new CampingStore(notifications, repository));
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try {
                app.stop();
            } finally {
                notifications.close();
            }
        }, "camping-store-shutdown"));
        int port = Integer.parseInt(System.getProperty("camping.port", "8080"));
        app.start("127.0.0.1", port);
    }

    static Javalin createApp(CampingStore store) {
        Javalin app = Javalin.create();
        RentalController controller = new RentalController(store);

        // Имена маршрутов такие же, как в методичке. В ответах идут наши аренды.
        app.get("/api/subscriptions", controller::getAll);
        app.get("/api/subscriptions/vip", controller::getVip);
        app.post("/api/subscriptions", controller::create);
        app.post("/api/billing/pay", controller::pay);
        app.post("/api/billing/deposit", controller::deposit);

        // Обработчик подбирается по классу ошибки, а ответ всегда отдаём в JSON.
        app.exception(BadRequestResponse.class, (error, ctx) ->
                ctx.status(400).json(Map.of("error", error.getMessage())));
        app.exception(IllegalArgumentException.class, (error, ctx) ->
                ctx.status(400).json(Map.of("error", error.getMessage())));
        app.exception(InvalidSubscriptionException.class, (error, ctx) ->
                ctx.status(400).json(Map.of("error", error.getMessage())));
        app.exception(InvalidEmailException.class, (error, ctx) ->
                ctx.status(400).json(Map.of("error", error.getMessage())));
        app.exception(InvalidPromoCodeException.class, (error, ctx) ->
                ctx.status(400).json(Map.of("error", error.getMessage())));
        app.exception(DuplicateSubscriptionException.class, (error, ctx) ->
                ctx.status(400).json(Map.of("error", error.getMessage())));
        app.exception(InsufficientFundsException.class, (error, ctx) ->
                ctx.status(400).json(Map.of("error", error.getMessage())));
        app.exception(PromoCodeExpiredException.class, (error, ctx) ->
                ctx.status(400).json(Map.of("error", error.getMessage())));
        app.exception(SubscriptionNotFoundException.class, (error, ctx) ->
                ctx.status(404).json(Map.of("error", error.getMessage())));
        app.exception(DataAccessException.class, (error, ctx) -> {
            log.error("Ошибка H2 при обработке запроса", error);
            ctx.status(500).json(Map.of("error", "Не удалось выполнить операцию с базой данных."));
        });
        app.exception(Exception.class, (error, ctx) -> {
            log.error("Ошибка при обработке запроса", error);
            ctx.status(500).json(Map.of("error", "Внутренняя ошибка сервера."));
        });
        return app;
    }
}
