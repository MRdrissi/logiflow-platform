package com.logiflow.delivery.infrastructure.sms;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClientException;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.*;

// A local HTTP server plays the mailbox.
class SimulatedSmsSenderTest {

    private final List<JsonNode> messages = new CopyOnWriteArrayList<>();
    private HttpServer server;
    private int status = 200;

    @BeforeEach
    void startMailbox() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v1/send", exchange -> {
            messages.add(JsonMapper.builder().build().readTree(exchange.getRequestBody()));
            exchange.sendResponseHeaders(status, -1);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stopMailbox() {
        server.stop(0);
    }

    private SimulatedSmsSender sender() {
        return new SimulatedSmsSender("http://127.0.0.1:" + server.getAddress().getPort());
    }

    @Test
    void putsTheMessageInTheMailbox() {
        sender().send("+212 600-000001", "The text");

        JsonNode message = messages.get(0);
        assertEquals("212600000001@sms.logiflow.local", message.at("/To/0/Email").asString());
        assertEquals("SMS to +212 600-000001", message.get("Subject").asString());
        assertEquals("The text", message.get("Text").asString());
    }

    @Test
    void reportsAnUnavailableMailbox() {
        status = 500;
        assertThrows(RestClientException.class, () -> sender().send("0600000002", "The text"));
        server.stop(0);
        assertThrows(RestClientException.class, () -> sender().send("0600000002", "The text"));
    }
}
