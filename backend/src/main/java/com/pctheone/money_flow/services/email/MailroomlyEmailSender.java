package com.pctheone.money_flow.services.email;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

//---- Mailroomly REST API (https://mailroomly.com/docs/developers/rest): POST /api/v1/messages with a Bearer key.
//---- Without MAILROOMLY_API_KEY (local dev) nothing is sent and a warning is logged.
@Component
public class MailroomlyEmailSender implements EmailSender {

    private static final Logger log = LoggerFactory.getLogger(MailroomlyEmailSender.class);

    private final String apiKey;
    private final String from;
    private final RestClient restClient;

    public MailroomlyEmailSender(@Value("${mailroomly.base-url:https://app.mailroomly.com}") String baseUrl,
                                 @Value("${mailroomly.api-key:}") String apiKey,
                                 @Value("${mailroomly.from:}") String from) {
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.from = from == null ? "" : from.trim();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build());
        requestFactory.setReadTimeout(Duration.ofSeconds(15));
        this.restClient = RestClient.builder().baseUrl(baseUrl).requestFactory(requestFactory).build();
        if (!isEnabled())
            log.warn("Email delivery is off: set MAILROOMLY_API_KEY and MAILROOMLY_FROM to send password reset emails.");
    }

    boolean isEnabled() {
        return !apiKey.isEmpty() && !from.isEmpty();
    }

    @Override
    public void send(EmailMessage message) {
        if (!isEnabled()) {
            log.warn("Email not sent (delivery is off): {}", message.subject());
            return;
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("from", from);
        body.put("to", List.of(message.to()));
        body.put("subject", message.subject());
        body.put("text", message.text());
        if (message.html() != null)
            body.put("html", message.html());
        body.put("stream", "transactional");
        if (message.idempotencyKey() != null)
            body.put("idempotencyKey", message.idempotencyKey());
        try {
            restClient.post()
                    .uri("/api/v1/messages")
                    .header("Authorization", "Bearer " + apiKey)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientResponseException e) {
            //---- The error body is {"error": {"code": ..., "message": ...}}; it never echoes the key.
            throw new EmailDeliveryException("Mailroomly refused the email: HTTP " + e.getStatusCode().value()
                    + " " + e.getResponseBodyAsString(), e);
        } catch (RestClientException e) {
            throw new EmailDeliveryException("Mailroomly unreachable: " + e.getMessage(), e);
        }
    }
}
