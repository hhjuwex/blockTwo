package org.sky.service.service.impl;

import lombok.extern.slf4j.Slf4j;
import org.sky.service.service.NotificationService;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

@Slf4j
public class AsyncEmailNotification implements NotificationService, AutoCloseable {
    private final EmailNotification email = new EmailNotification();
    private final ExecutorService executor;

    public AsyncEmailNotification() {
        AtomicInteger number = new AtomicInteger();
        executor = Executors.newFixedThreadPool(3,
                task -> new Thread(task, "email-worker-" + number.incrementAndGet()));
    }

    @Override
    public void sendNotification(String message, String recipient) {
        // Чек отдаём в очередь после списания: запрос может завершиться, пока письмо готовится.
        try {
            CompletableFuture.runAsync(() -> sendWithDelay(message, recipient), executor)
                    .exceptionally(error -> {
                        log.error("Ошибка фоновой отправки чека", error);
                        return null;
                    });
        } catch (RejectedExecutionException e) {
            log.warn("Пул отправки чеков уже остановлен", e);
        }
    }

    private void sendWithDelay(String message, String recipient) {
        log.info("Начинаем отправку чека");
        try {
            Thread.sleep(2000); // Имитируем задержку почтового сервиса.
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return;
        }
        email.sendNotification(message, recipient);
    }

    @Override
    public void close() {
        executor.shutdown();
        try {
            if (!executor.awaitTermination(5, TimeUnit.SECONDS)) {
                executor.shutdownNow();
            }
        } catch (InterruptedException e) {
            executor.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
}
