package com.logiflow.gateway;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import reactor.core.publisher.Mono;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "eureka.client.enabled=false",
                "logiflow.cors.allowed-origins=http://localhost:6062"
        }
)
class GatewayRoutingTests {

    private static final String TEST_TOKEN = "routing-test-token";

    @MockitoBean
    private ReactiveJwtDecoder jwtDecoder;

    @LocalServerPort
    private int gatewayPort;

    private static final HttpServer backend = startBackend();

    private static final HttpClient httpClient =
            HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(5))
                    .build();

    @BeforeEach
    void configureJwtDecoder() {
        Instant now = Instant.now();
        Jwt jwt = Jwt.withTokenValue(TEST_TOKEN)
                .header("alg", "RS256")
                .subject("routing-test-user")
                .issuedAt(now)
                .expiresAt(now.plusSeconds(300))
                .build();

        // Real HTTP requests pass through the production security filter chain.
        when(jwtDecoder.decode(TEST_TOKEN)).thenReturn(Mono.just(jwt));
    }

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

    // ==================================================
    // HTTP REQUEST HELPERS
    // ==================================================

    private HttpResponse<String> get(String path) throws Exception {
        return get(path, true);
    }

    private HttpResponse<String> get(String path, boolean authenticated) throws Exception {

        HttpRequest.Builder request = HttpRequest.newBuilder()
                .uri(URI.create(
                        "http://localhost:" + gatewayPort + path
                ))
                .timeout(Duration.ofSeconds(10))
                .GET();

        if (authenticated) {
            request.header("Authorization", "Bearer " + TEST_TOKEN);
        }

        return httpClient.send(
                request.build(),
                HttpResponse.BodyHandlers.ofString()
        );
    }

    private HttpResponse<String> preflight(String origin)
            throws Exception {

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(
                        "http://localhost:" + gatewayPort
                                + "/api/discovery/test"
                ))
                .header("Origin", origin)
                .header("Access-Control-Request-Method", "GET")
                .header(
                        "Access-Control-Request-Headers",
                        "Authorization, Content-Type"
                )
                .timeout(Duration.ofSeconds(10))
                .method(
                        "OPTIONS",
                        HttpRequest.BodyPublishers.noBody()
                )
                .build();

        return httpClient.send(
                request,
                HttpResponse.BodyHandlers.ofString()
        );
    }

    // ==================================================
    // SERVICE DISCOVERY AND ROUTING TESTS
    // ==================================================

    @Test
    void shouldRejectApiRequestWithoutToken() throws Exception {
        assertEquals(401, get("/api/discovery/test", false).statusCode());
        verifyNoInteractions(jwtDecoder);
    }

    @Test
    void shouldDiscoverPublicServiceAndPreservePath()
            throws Exception {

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

    // ==================================================
    // CORS TESTS
    // ==================================================

    @Test
    void shouldAllowFlutterWebOrigin() throws Exception {

        String origin = "http://localhost:6062";

        HttpResponse<String> response = preflight(origin);

        assertEquals(200, response.statusCode());
        verifyNoInteractions(jwtDecoder);

        assertEquals(
                origin,
                response.headers()
                        .firstValue("Access-Control-Allow-Origin")
                        .orElse("")
        );

        assertTrue(
                response.headers()
                        .firstValue("Access-Control-Allow-Methods")
                        .orElse("")
                        .contains("GET")
        );

        String allowedHeaders = response.headers()
                .firstValue("Access-Control-Allow-Headers")
                .orElse("")
                .toLowerCase(Locale.ROOT);

        assertTrue(allowedHeaders.contains("authorization"));
        assertTrue(allowedHeaders.contains("content-type"));

        assertEquals(
                "3600",
                response.headers()
                        .firstValue("Access-Control-Max-Age")
                        .orElse("")
        );

        assertFalse(
                response.headers()
                        .firstValue("Access-Control-Allow-Credentials")
                        .isPresent()
        );
    }

    @Test
    void shouldRejectDirectNextJsBrowserAccess()
            throws Exception {

        HttpResponse<String> response =
                preflight("http://localhost:6063");

        assertEquals(403, response.statusCode());

        assertFalse(
                response.headers()
                        .firstValue("Access-Control-Allow-Origin")
                        .isPresent()
        );
    }

    @Test
    void shouldRejectUnauthorizedOrigin() throws Exception {

        HttpResponse<String> response =
                preflight("http://localhost:9999");

        assertEquals(403, response.statusCode());

        assertFalse(
                response.headers()
                        .firstValue("Access-Control-Allow-Origin")
                        .isPresent()
        );
    }

    @Test
    void shouldIncludeCorsHeadersInApiResponse()
            throws Exception {

        String origin = "http://localhost:6062";

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(
                        "http://localhost:" + gatewayPort
                                + "/api/discovery/test"
                ))
                .header("Origin", origin)
                .header("Authorization", "Bearer " + TEST_TOKEN)
                .timeout(Duration.ofSeconds(10))
                .GET()
                .build();

        HttpResponse<String> response = httpClient.send(
                request,
                HttpResponse.BodyHandlers.ofString()
        );

        assertEquals(200, response.statusCode());

        assertEquals(
                "/api/discovery/test",
                response.body()
        );

        assertEquals(
                origin,
                response.headers()
                        .firstValue("Access-Control-Allow-Origin")
                        .orElse("")
        );

        assertFalse(
                response.headers()
                        .firstValue("Access-Control-Allow-Credentials")
                        .isPresent()
        );
    }

    // ==================================================
    // CLEANUP
    // ==================================================

    @AfterAll
    static void stopBackend() {
        backend.stop(0);
    }
}
