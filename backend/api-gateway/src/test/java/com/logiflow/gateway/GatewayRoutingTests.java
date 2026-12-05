package com.logiflow.gateway;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "eureka.client.enabled=false"
)
class GatewayRoutingTests {

    @LocalServerPort
    private int gatewayPort;

    private static final HttpServer backend = startBackend();

    private static final HttpClient httpClient =
            HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(5))
                    .build();

    private static HttpServer startBackend() {
        try {
            HttpServer server = HttpServer.create(
                    new InetSocketAddress("127.0.0.1", 0), 0
            );

            server.createContext("/", exchange -> {

                byte[] response = exchange.getRequestURI()
                        .getPath()
                        .getBytes(StandardCharsets.UTF_8);

                exchange.sendResponseHeaders(200, response.length);

                try (var body = exchange.getResponseBody()) {
                    body.write(response);
                }
            });

            server.start();

            return server;

        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @DynamicPropertySource
    static void configureServices(DynamicPropertyRegistry registry) {

        String backendUri = "http://127.0.0.1:"
                + backend.getAddress().getPort();

        // Public service
        registry.add(
                "spring.cloud.discovery.client.simple.instances.logiflow-api[0].uri",
                () -> backendUri
        );

        registry.add(
                "spring.cloud.discovery.client.simple.instances.logiflow-api[0].metadata.gateway-public",
                () -> "true"
        );

        registry.add(
                "spring.cloud.discovery.client.simple.instances.logiflow-api[0].metadata.gateway-path",
                () -> "/api/discovery/**"
        );

        // Internal service
        registry.add(
                "spring.cloud.discovery.client.simple.instances.internal-service[0].uri",
                () -> backendUri
        );

        registry.add(
                "spring.cloud.discovery.client.simple.instances.internal-service[0].metadata.gateway-public",
                () -> "false"
        );

        registry.add(
                "spring.cloud.discovery.client.simple.instances.internal-service[0].metadata.gateway-path",
                () -> "/api/internal/**"
        );
    }

    private HttpResponse<String> get(String path) throws Exception {

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(
                        "http://localhost:" + gatewayPort + path
                ))
                .timeout(Duration.ofSeconds(10))
                .GET()
                .build();

        return httpClient.send(
                request,
                HttpResponse.BodyHandlers.ofString()
        );
    }

    @Test
    void shouldDiscoverPublicServiceAndPreservePath() throws Exception {

        HttpResponse<String> response =
                get("/api/discovery/test");

        assertEquals(200, response.statusCode());
        assertEquals("/api/discovery/test", response.body());
    }

    @Test
    void shouldNotExposeInternalService() throws Exception {

        assertEquals(
                404,
                get("/api/internal/test").statusCode()
        );
    }

    @Test
    void shouldNotRouteDownstreamActuator() throws Exception {

        assertEquals(
                404,
                get("/actuator/info").statusCode()
        );
    }

    @Test
    void shouldRejectUnknownRoute() throws Exception {

        assertEquals(
                404,
                get("/api/unknown/test").statusCode()
        );
    }

    @AfterAll
    static void stopBackend() {
        backend.stop(0);
    }
}