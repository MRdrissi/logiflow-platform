package com.logiflow.notification.infrastructure.channel;

import com.logiflow.notification.domain.model.Channel;
import com.logiflow.notification.domain.service.ChannelSender;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.Map;

// Puts each push notification in the local mailbox (Mailpit). US-06-03 replaces it with FCM.
@Component
class SimulatedPushSender implements ChannelSender {

    private static final Duration TIMEOUT = Duration.ofSeconds(3);

    private final RestClient mailbox;

    SimulatedPushSender(@Value("${push.simulator.base-url}") String baseUrl) {

        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(TIMEOUT).build());
        requestFactory.setReadTimeout(TIMEOUT);

        this.mailbox = RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(requestFactory)
                .build();
    }

    @Override
    public Channel channel() {
        return Channel.PUSH;
    }

    @Override
    public void send(String accountId, String title, String body) {
        mailbox.post()
                .uri("/api/v1/send")
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of(
                        "From", Map.of("Email", "push@logiflow.local", "Name", "LogiFlow Push"),
                        "To", List.of(Map.of("Email", accountId + "@push.logiflow.local")),
                        "Subject", title,
                        "Text", body))
                .retrieve()
                .toBodilessEntity();
    }
}
