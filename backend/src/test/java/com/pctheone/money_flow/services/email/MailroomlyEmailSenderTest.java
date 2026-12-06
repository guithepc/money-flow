package com.pctheone.money_flow.services.email;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

//---- Talks to a local stand-in for the Mailroomly API: checks the request shape and the error handling.
class MailroomlyEmailSenderTest {

    private static final EmailMessage MESSAGE =
            new EmailMessage("user@example.com", "Subject", "Text body", "<p>Html</p>", "password-reset-abc");

    HttpServer server;
    String baseUrl;
    final AtomicReference<String> path = new AtomicReference<>();
    final AtomicReference<String> authorization = new AtomicReference<>();
    final AtomicReference<String> body = new AtomicReference<>();
    final AtomicInteger calls = new AtomicInteger();
    volatile int status = 202;
    volatile String responseBody = "{\"id\":\"msg_1\",\"status\":\"QUEUED\"}";

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            calls.incrementAndGet();
            path.set(exchange.getRequestMethod() + " " + exchange.getRequestURI().getPath());
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] bytes = responseBody.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void postsTheMessageWithTheBearerKey() {
        new MailroomlyEmailSender(baseUrl, "mp_test_key", "Money Flow <no-reply@mail.example.com>").send(MESSAGE);

        Assertions.assertEquals("POST /api/v1/messages", path.get());
        Assertions.assertEquals("Bearer mp_test_key", authorization.get());
        String json = body.get();
        Assertions.assertTrue(json.contains("\"from\":\"Money Flow <no-reply@mail.example.com>\""), json);
        Assertions.assertTrue(json.contains("\"to\":[\"user@example.com\"]"), json);
        Assertions.assertTrue(json.contains("\"subject\":\"Subject\""), json);
        Assertions.assertTrue(json.contains("\"text\":\"Text body\""), json);
        Assertions.assertTrue(json.contains("\"html\":\"<p>Html</p>\""), json);
        Assertions.assertTrue(json.contains("\"stream\":\"transactional\""), json);
        Assertions.assertTrue(json.contains("\"idempotencyKey\":\"password-reset-abc\""), json);
    }

    @Test
    void refusalBecomesADeliveryExceptionWithTheErrorCode() {
        status = 422;
        responseBody = "{\"error\":{\"code\":\"DOMAIN_NOT_VERIFIED\",\"message\":\"Domain not verified\"}}";

        EmailDeliveryException e = Assertions.assertThrows(EmailDeliveryException.class,
                () -> new MailroomlyEmailSender(baseUrl, "mp_test_key", "no-reply@mail.example.com").send(MESSAGE));

        Assertions.assertTrue(e.getMessage().contains("422"), e.getMessage());
        Assertions.assertTrue(e.getMessage().contains("DOMAIN_NOT_VERIFIED"), e.getMessage());
        Assertions.assertFalse(e.getMessage().contains("mp_test_key"));
    }

    @Test
    void withoutKeyOrSenderNothingIsSent() {
        new MailroomlyEmailSender(baseUrl, "", "no-reply@mail.example.com").send(MESSAGE);
        new MailroomlyEmailSender(baseUrl, "mp_test_key", " ").send(MESSAGE);

        Assertions.assertEquals(0, calls.get());
    }
}
