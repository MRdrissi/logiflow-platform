package com.logiflow.delivery.infrastructure.sms;

import com.logiflow.delivery.domain.service.SmsSender;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.Map;

// Puts each SMS in the local mailbox (Mailpit) instead of the logs, which must never
// contain a code. EPIC-06 replaces it with a real provider.
@Component
public class SimulatedSmsSender implements SmsSender {

    private static final Duration TIMEOUT = Duration.ofSeconds(3);

    private final RestClient mailbox;

    public SimulatedSmsSender(@Value("${sms.simulator.base-url}") String baseUrl) {

        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(TIMEOUT).build());
        requestFactory.setReadTimeout(TIMEOUT);

        this.mailbox = RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(requestFactory)
                .build();
    }

    @Override
    public void send(String phoneNumber, String text) {

        // Contacts are free text: only the digits are safe in an email address.
        String digits = phoneNumber.replaceAll("[^0-9]", "");

        mailbox.post()
                .uri("/api/v1/send")
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of(
                        "From", Map.of("Email", "sms@logiflow.local", "Name", "LogiFlow SMS"),
                        "To", List.of(Map.of("Email",
                                (digits.isEmpty() ? "unknown" : digits) + "@sms.logiflow.local")),
                        "Subject", "SMS to " + phoneNumber,
                        "Text", text))
                .retrieve()
                .toBodilessEntity();
    }
}
