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
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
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

    private static final String CLIENT_TOKEN = "routing-client-token";

    private static final String ADMIN_TOKEN = "routing-admin-token";

    private static final String ALL_ROLES_TOKEN = "routing-all-roles-token";

    @MockitoBean
    private ReactiveJwtDecoder jwtDecoder;

    @LocalServerPort
    private int gatewayPort;

    private static final HttpServer backend = startBackend("");

    private static final HttpServer deliveryBackend =
            startBackend("delivery-service");

    private static final HttpServer driverBackend =
            startBackend("driver-service");

    private static final HttpServer trackingBackend =
            startBackend("tracking-service");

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

        mockTokenWithRoles(CLIENT_TOKEN, List.of("CLIENT"), now);
        mockTokenWithRoles(ADMIN_TOKEN, List.of("ADMIN"), now);
        mockTokenWithRoles(
                ALL_ROLES_TOKEN,
                List.of("CLIENT", "DRIVER", "ADMIN"),
                now
        );
    }

    private void mockTokenWithRoles(
            String token,
            List<String> roles,
            Instant now
    ) {
        Jwt jwt = Jwt.withTokenValue(token)
                .header("alg", "RS256")
                .subject("routing-" + token)
                .issuedAt(now)
                .expiresAt(now.plusSeconds(300))
                .claim("realm_access", Map.of("roles", roles))
                .build();

        when(jwtDecoder.decode(token)).thenReturn(Mono.just(jwt));
    }

    private static HttpServer startBackend(String serviceName) {
        try {
            HttpServer server = HttpServer.create(
                    new InetSocketAddress("127.0.0.1", 0), 0
            );

            server.createContext("/", exchange -> {

                // The body identifies the service and the forwarded path.
                byte[] response = (serviceName + exchange.getRequestURI()
                        .getPath())
                        .getBytes(StandardCharsets.UTF_8);

                exchange.sendResponseHeaders(200, response.length);

                try (var body = exchange.getResponseBody()) {
                    body.write(response);
                }
            });

            // A stream that stays open after its first event.
            server.createContext("/api/tracking/tours/stream", exchange -> {
                exchange.getResponseHeaders().set("Content-Type", "text/event-stream");
                exchange.sendResponseHeaders(200, 0);
                exchange.getResponseBody().write("data: first\n\n".getBytes(StandardCharsets.UTF_8));
                exchange.getResponseBody().flush();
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
                () -> "/api/me,/api/discovery/**,/api/client/**,/api/driver/**,/api/admin/**"
        );

        // Delivery service
        registry.add(
                "spring.cloud.discovery.client.simple.instances.delivery-service[0].uri",
                () -> "http://127.0.0.1:" + deliveryBackend.getAddress().getPort()
        );

        registry.add(
                "spring.cloud.discovery.client.simple.instances.delivery-service[0].metadata.gateway-public",
                () -> "true"
        );

        registry.add(
                "spring.cloud.discovery.client.simple.instances.delivery-service[0].metadata.gateway-path",
                () -> "/api/deliveries/**"
        );

        // Driver service
        registry.add(
                "spring.cloud.discovery.client.simple.instances.driver-service[0].uri",
                () -> "http://127.0.0.1:" + driverBackend.getAddress().getPort()
        );

        registry.add(
                "spring.cloud.discovery.client.simple.instances.driver-service[0].metadata.gateway-public",
                () -> "true"
        );

        registry.add(
                "spring.cloud.discovery.client.simple.instances.driver-service[0].metadata.gateway-path",
                () -> "/api/drivers/**"
        );

        // Tracking service
        registry.add(
                "spring.cloud.discovery.client.simple.instances.tracking-service[0].uri",
                () -> "http://127.0.0.1:" + trackingBackend.getAddress().getPort()
        );

        registry.add(
                "spring.cloud.discovery.client.simple.instances.tracking-service[0].metadata.gateway-public",
                () -> "true"
        );

        registry.add(
                "spring.cloud.discovery.client.simple.instances.tracking-service[0].metadata.gateway-path",
                () -> "/api/tracking/**"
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
        return get(path, authenticated ? TEST_TOKEN : null);
    }

    private HttpResponse<String> get(String path, String token) throws Exception {

        HttpRequest.Builder request = HttpRequest.newBuilder()
                .uri(URI.create(
                        "http://localhost:" + gatewayPort + path
                ))
                .timeout(Duration.ofSeconds(10))
                .GET();

        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }

        return httpClient.send(
                request.build(),
                HttpResponse.BodyHandlers.ofString()
        );
    }

    @Test
    void permitsIdempotencyKeyFromFlutterForDeliveryCommands() throws Exception {
        var request = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + gatewayPort + "/api/deliveries"))
                .header("Origin", "http://localhost:6062")
                .header("Access-Control-Request-Method", "POST")
                .header("Access-Control-Request-Headers", "Authorization, Content-Type, Idempotency-Key")
                .timeout(Duration.ofSeconds(10))
                .method("OPTIONS", HttpRequest.BodyPublishers.noBody()).build();
        var response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        assertEquals(200, response.statusCode());
        assertTrue(response.headers().firstValue("Access-Control-Allow-Headers")
                .orElse("").toLowerCase(Locale.ROOT).contains("idempotency-key"));
        verifyNoInteractions(jwtDecoder);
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
    void shouldRouteEveryAdvertisedApiPattern() throws Exception {

        for (String path : List.of(
                "/api/me",
                "/api/discovery/test",
                "/api/client/test",
                "/api/driver/test",
                "/api/admin/test"
        )) {
            HttpResponse<String> response = get(path, ALL_ROLES_TOKEN);

            assertEquals(200, response.statusCode(), path);
            assertEquals(path, response.body());
        }
    }

    @Test
    void shouldDiscoverDeliveryServiceAndPreservePath()
            throws Exception {

        HttpResponse<String> response =
                get("/api/deliveries/discovery/test", CLIENT_TOKEN);

        assertEquals(200, response.statusCode());
        assertEquals(
                "delivery-service/api/deliveries/discovery/test",
                response.body()
        );
    }

    @Test
    void shouldRejectDeliveryRequestWithoutToken() throws Exception {
        assertEquals(
                401,
                get("/api/deliveries/discovery/test", false).statusCode()
        );
    }

    @Test
    void shouldRejectDeliveryRequestWithoutBusinessRole()
            throws Exception {

        assertEquals(
                403,
                get("/api/deliveries/discovery/test").statusCode()
        );
    }

    // "/api/driver/**" (Backend API) and "/api/drivers/**" must not overlap.
    @Test
    void shouldDiscoverDriverServiceAndPreservePath()
            throws Exception {

        HttpResponse<String> response =
                get("/api/drivers/discovery/test", ADMIN_TOKEN);

        assertEquals(200, response.statusCode());
        assertEquals(
                "driver-service/api/drivers/discovery/test",
                response.body()
        );
    }

    @Test
    void shouldDiscoverTrackingServiceAndPreservePath()
            throws Exception {

        HttpResponse<String> response =
                get("/api/tracking/deliveries/1", CLIENT_TOKEN);

        assertEquals(200, response.statusCode());
        assertEquals(
                "tracking-service/api/tracking/deliveries/1",
                response.body()
        );
    }

    @Test
    void shouldForwardEachEventWithoutWaitingForTheEndOfTheStream()
            throws Exception {

        HttpRequest request = HttpRequest.newBuilder(URI.create(
                        "http://localhost:" + gatewayPort + "/api/tracking/tours/stream"))
                .header("Authorization", "Bearer " + ADMIN_TOKEN)
                .timeout(Duration.ofSeconds(10))
                .build();

        HttpResponse<InputStream> response = httpClient.send(
                request, HttpResponse.BodyHandlers.ofInputStream());

        try (InputStream body = response.body()) {
            assertEquals(200, response.statusCode());
            assertEquals("data: first", assertTimeoutPreemptively(Duration.ofSeconds(10),
                    () -> new String(body.readNBytes(11), StandardCharsets.UTF_8)));
        }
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
        deliveryBackend.stop(0);
        driverBackend.stop(0);
    }
}
