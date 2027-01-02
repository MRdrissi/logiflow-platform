package com.logiflow.notification.infrastructure.channel;

import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClientException;

import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class SimulatedPushSenderTest {

    private final AtomicReference<String> received = new AtomicReference<>();
    private int status = 200;
    private HttpServer mailbox;

    @BeforeEach
    void start() throws IOException {
        mailbox = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        mailbox.createContext("/api/v1/send", exchange -> {
            received.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            exchange.sendResponseHeaders(status, -1);
            exchange.close();
        });
        mailbox.start();
    }

    @AfterEach
    void stop() {
        mailbox.stop(0);
    }

    private SimulatedPushSender sender() {
        return new SimulatedPushSender("http://localhost:" + mailbox.getAddress().getPort());
    }

    @Test
    void theAccountReceivesTheTitleAndTheText() {
        sender().send("client-1", "Parcel delivered", "Delivery LF-1 is complete.");

        var mail = JsonMapper.builder().build().readTree(received.get());
        assertEquals("client-1@push.logiflow.local", mail.at("/To/0/Email").asString());
        assertEquals("Parcel delivered", mail.get("Subject").asString());
        assertEquals("Delivery LF-1 is complete.", mail.get("Text").asString());
    }

    @Test
    void aRefusedSendingIsAFailure() {
        status = 500;
        assertThrows(RestClientException.class, () -> sender().send("client-1", "Title", "Body"));
    }
}
