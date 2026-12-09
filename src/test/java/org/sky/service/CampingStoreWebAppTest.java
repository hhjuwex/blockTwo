package org.sky.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.javalin.Javalin;
import org.junit.jupiter.api.Test;
import org.sky.service.billing.CampingStore;
import org.sky.service.repository.TentRepository;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CampingStoreWebAppTest {
    private final HttpClient client = HttpClient.newHttpClient();
    private final ObjectMapper json = new ObjectMapper();

    @Test
    void shouldRegisterListAndPayThroughHttp() throws Exception {
        TentRepository repository = newRepository();
        repository.initDatabase();
        Javalin app = start(repository);
        try {
            // Создаём аренду по сети и проверяем, что JSON на чтении сохранил оба спальника.
            JsonNode created = request(app, "/api/subscriptions", 201, """
                    {"email":"api@example.test","phone":"+79000000000","name":"Турклуб",
                     "type":"CORPORATE","size":"4-person","basePrice":2000,"tentsCount":3,
                     "bags":[{"name":"Летний","price":400},{"name":"Семейный","price":700}]}
                    """);
            assertEquals(10700, created.get("totalPrice").asDouble());
            JsonNode rental = request(app, "/api/subscriptions", 200, null).get(0);
            assertEquals("api@example.test", rental.get("email").asText());
            assertEquals(2, rental.get("bags").size());
            assertEquals(1, request(app, "/api/subscriptions/vip?min=10000", 200, null).size());
            assertEquals(0, request(app, "/api/subscriptions/vip?min=10700", 200, null).size());

            String payment = """
                    {"email":"api@example.test"}
                    """;
            assertTrue(request(app, "/api/billing/pay", 400, payment).has("error"));
            request(app, "/api/billing/deposit", 200, """
                    {"email":"api@example.test","amount":15000}
                    """);
            assertEquals(10700, request(app, "/api/billing/pay", 200, payment).get("amount").asDouble());
            assertEquals(4300, repository.getBalance("api@example.test"));
            assertTrue(request(app, "/api/billing/pay", 404, """
                    {"email":"missing@example.test"}
                    """).has("error"));
            assertTrue(request(app, "/api/billing/pay", 400, "{\"email\":").has("error"));
        } finally {
            app.stop();
        }
    }

    @Test
    void shouldReturnJsonOnDatabaseFailure() throws Exception {
        // Без схемы запрос списка упадёт в H2, а клиент должен получить JSON с кодом 500.
        Javalin app = start(newRepository());
        try {
            JsonNode response = request(app, "/api/subscriptions", 500, null);
            assertEquals("Не удалось выполнить операцию с базой данных.", response.get("error").asText());
        } finally {
            app.stop();
        }
    }

    private TentRepository newRepository() {
        return new TentRepository("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
    }

    private Javalin start(TentRepository repository) {
        return CampingStoreWebApp.createApp(new CampingStore((message, recipient) -> {}, repository))
                .start("127.0.0.1", 0);
    }

    private JsonNode request(Javalin app, String path, int status, String body) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + app.port() + path))
                .timeout(Duration.ofSeconds(5));
        if (body != null) {
            request.header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body));
        }
        HttpResponse<String> result = client.send(request.build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(status, result.statusCode(), result.body());
        assertTrue(result.headers().firstValue("Content-Type").orElse("").startsWith("application/json"));
        return json.readTree(result.body());
    }
}
