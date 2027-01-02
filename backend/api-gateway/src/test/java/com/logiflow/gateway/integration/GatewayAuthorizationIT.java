package com.logiflow.gateway.integration;

import com.logiflow.gateway.support.TestJwtIssuer;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jose.util.JSONObjectUtils;
import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.annotation.DirtiesContext;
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
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("security")
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "eureka.client.enabled=false"
        }
)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@Execution(ExecutionMode.SAME_THREAD)
class GatewayAuthorizationIT {

    private static final TestJwtIssuer ISSUER =
            new TestJwtIssuer();

    private static final AtomicInteger BACKEND_REQUESTS =
            new AtomicInteger();

    private static final AtomicReference<String> LAST_AUTHORIZATION =
            new AtomicReference<>();

    private static final HttpServer BACKEND =
            startBackend();

    private static final HttpClient HTTP_CLIENT =
            HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(5))
                    .build();

    @LocalServerPort
    private int port;

    // ==================================================
    // TEST INFRASTRUCTURE
    // ==================================================

    @DynamicPropertySource
    static void configureTestInfrastructure(
            DynamicPropertyRegistry registry
    ) {

        registry.add(
                "spring.security.oauth2.resourceserver.jwt.issuer-uri",
                ISSUER::issuer
        );

        registry.add(
                "spring.security.oauth2.resourceserver.jwt.jwk-set-uri",
                ISSUER::jwksUri
        );

        registry.add(
                "spring.cloud.discovery.client.simple.instances.logiflow-api[0].uri",
                () -> "http://127.0.0.1:"
                        + BACKEND.getAddress().getPort()
        );

        registry.add(
                "spring.cloud.discovery.client.simple.instances.logiflow-api[0].metadata.gateway-public",
                () -> "true"
        );

        registry.add(
                "spring.cloud.discovery.client.simple.instances.logiflow-api[0].metadata.gateway-path",
                () -> "/api/**"
        );
    }

    private static HttpServer startBackend() {

        try {
            HttpServer server = HttpServer.create(
                    new InetSocketAddress("127.0.0.1", 0),
                    0
            );

            server.createContext("/", exchange -> {

                BACKEND_REQUESTS.incrementAndGet();

                LAST_AUTHORIZATION.set(
                        exchange.getRequestHeaders()
                                .getFirst("Authorization")
                );

                byte[] response = exchange.getRequestURI()
                        .getPath()
                        .getBytes(StandardCharsets.UTF_8);

                try {
                    exchange.sendResponseHeaders(
                            200,
                            response.length
                    );

                    try (var body = exchange.getResponseBody()) {
                        body.write(response);
                    }

                } finally {
                    exchange.close();
                }
            });

            server.start();

            return server;

        } catch (IOException e) {
            throw new IllegalStateException(
                    "Cannot start simulated backend",
                    e
            );
        }
    }

    // ==================================================
    // AUTHORIZED ACCESS
    // ==================================================

    @ParameterizedTest
    @CsvSource({
            "/api/client/test, CLIENT",
            "/api/driver/test, DRIVER",
            "/api/admin/test, ADMIN",
            "/api/drivers/me, DRIVER",
            "/api/tracking/me/positions, DRIVER",
            "/api/tracking/deliveries/a18a512b-7f91-44ac-8f07-c5e29e2db311, CLIENT",
            "/api/tracking/deliveries/a18a512b-7f91-44ac-8f07-c5e29e2db311, ADMIN",
            "/api/tracking/drivers/a18a512b-7f91-44ac-8f07-c5e29e2db311/tour, ADMIN",
            "/api/tracking/me/stream, DRIVER",
            "/api/tracking/deliveries/a18a512b-7f91-44ac-8f07-c5e29e2db311/stream, CLIENT",
            "/api/tracking/tours/stream, ADMIN",
            "/api/drivers/me/shift/start, DRIVER",
            "/api/deliveries/a18a512b-7f91-44ac-8f07-c5e29e2db311/pickup, DRIVER",
            "/api/deliveries/a18a512b-7f91-44ac-8f07-c5e29e2db311/pickup/arrival, DRIVER",
            "/api/deliveries/a18a512b-7f91-44ac-8f07-c5e29e2db311/drop-off, DRIVER",
            "/api/deliveries/a18a512b-7f91-44ac-8f07-c5e29e2db311/drop-off/arrival, DRIVER",
            "/api/deliveries/a18a512b-7f91-44ac-8f07-c5e29e2db311/return, DRIVER",
            "/api/deliveries/a18a512b-7f91-44ac-8f07-c5e29e2db311/return/confirmation, DRIVER",
            "/api/deliveries/a18a512b-7f91-44ac-8f07-c5e29e2db311/driver-history, DRIVER",
            "/api/deliveries/a18a512b-7f91-44ac-8f07-c5e29e2db311, CLIENT",
            "/api/drivers, ADMIN",
            "/api/drivers/discovery/test, ADMIN"
    })
    void shouldForwardRequestWithCorrectRole(
            String endpoint,
            String role
    ) throws Exception {

        String token = ISSUER.sign(
                withRoles(List.of(role)).build()
        );

        assertForwarded(endpoint, token);
    }

    @ParameterizedTest
    @ValueSource(strings = {"CLIENT", "DRIVER", "ADMIN"})
    void shouldAllowAuthenticatedIdentityEndpoint(
            String role
    ) throws Exception {

        String token = ISSUER.sign(
                withRoles(List.of(role)).build()
        );

        assertForwarded("/api/me", token);
    }

    // ==================================================
    // FORBIDDEN ACCESS
    // ==================================================

    @ParameterizedTest
    @CsvSource({
            "/api/client/test, DRIVER",
            "/api/client/test, ADMIN",
            "/api/driver/test, CLIENT",
            "/api/driver/test, ADMIN",
            "/api/admin/test, CLIENT",
            "/api/admin/test, DRIVER",
            "/api/drivers/me, CLIENT",
            "/api/tracking/me/positions, CLIENT",
            "/api/tracking/deliveries/a18a512b-7f91-44ac-8f07-c5e29e2db311, DRIVER",
            "/api/tracking/drivers/a18a512b-7f91-44ac-8f07-c5e29e2db311/tour, CLIENT",
            "/api/tracking/drivers/a18a512b-7f91-44ac-8f07-c5e29e2db311/tour, DRIVER",
            "/api/tracking/me/stream, CLIENT",
            "/api/tracking/deliveries/a18a512b-7f91-44ac-8f07-c5e29e2db311/stream, DRIVER",
            "/api/tracking/tours/stream, CLIENT",
            "/api/tracking/tours/stream, DRIVER",
            "/api/drivers/me, ADMIN",
            "/api/drivers/me/shift/start, ADMIN",
            "/api/deliveries/a18a512b-7f91-44ac-8f07-c5e29e2db311/pickup, CLIENT",
            "/api/deliveries/a18a512b-7f91-44ac-8f07-c5e29e2db311/pickup/arrival, ADMIN",
            "/api/deliveries/a18a512b-7f91-44ac-8f07-c5e29e2db311/pickup/confirmation, CLIENT",
            "/api/deliveries/a18a512b-7f91-44ac-8f07-c5e29e2db311/drop-off, CLIENT",
            "/api/deliveries/a18a512b-7f91-44ac-8f07-c5e29e2db311/drop-off/arrival, ADMIN",
            "/api/deliveries/a18a512b-7f91-44ac-8f07-c5e29e2db311/drop-off/verification, CLIENT",
            "/api/deliveries/a18a512b-7f91-44ac-8f07-c5e29e2db311/return, CLIENT",
            "/api/deliveries/a18a512b-7f91-44ac-8f07-c5e29e2db311/return/confirmation, ADMIN",
            "/api/deliveries/a18a512b-7f91-44ac-8f07-c5e29e2db311/driver-history, CLIENT",
            "/api/deliveries/a18a512b-7f91-44ac-8f07-c5e29e2db311/driver-history, ADMIN",
            "/api/deliveries/a18a512b-7f91-44ac-8f07-c5e29e2db311/pickup/confirmation, ADMIN",
            "/api/deliveries/a18a512b-7f91-44ac-8f07-c5e29e2db311, DRIVER",
            "/api/drivers, CLIENT",
            "/api/drivers, DRIVER",
            "/api/drivers/discovery/test, DRIVER"
    })
    void shouldRejectIncorrectRoleWithoutForwarding(
            String endpoint,
            String role
    ) throws Exception {

        String token = ISSUER.sign(
                withRoles(List.of(role)).build()
        );

        assertRejected(endpoint, token, 403);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "/api/client/test",
            "/api/driver/test",
            "/api/admin/test"
    })
    void shouldRejectScopesWithoutBusinessRole(
            String endpoint
    ) throws Exception {

        JWTClaimsSet claims = validClaims()
                .claim("scope", "openid CLIENT DRIVER ADMIN")
                .build();

        assertRejected(
                endpoint,
                ISSUER.sign(claims),
                403
        );
    }

    @ParameterizedTest
    @CsvSource({
            "/api/client/test, 200",
            "/api/driver/test, 200",
            "/api/admin/test, 403"
    })
    void shouldAuthorizeAccordingToMultipleRoles(
            String endpoint,
            int expectedStatus
    ) throws Exception {

        String token = ISSUER.sign(
                withRoles(List.of("CLIENT", "DRIVER"))
                        .build()
        );

        if (expectedStatus == 200) {
            assertForwarded(endpoint, token);
        } else {
            assertRejected(endpoint, token, expectedStatus);
        }
    }

    // ==================================================
    // AUTHENTICATION FAILURES
    // ==================================================

    @ParameterizedTest
    @ValueSource(strings = {
            "/api/me",
            "/api/client/test",
            "/api/driver/test",
            "/api/admin/test",
            "/api/drivers/me",
            "/api/drivers"
    })
    void shouldRejectMissingTokenWithoutForwarding(
            String endpoint
    ) throws Exception {

        assertRejected(endpoint, null, 401);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "/api/me",
            "/api/client/test",
            "/api/driver/test",
            "/api/admin/test"
    })
    void shouldRejectMalformedTokenWithoutForwarding(
            String endpoint
    ) throws Exception {

        assertRejected(endpoint, "invalid-token", 401);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "/api/me",
            "/api/client/test",
            "/api/driver/test",
            "/api/admin/test"
    })
    void shouldRejectIncorrectSignatureWithoutForwarding(
            String endpoint
    ) throws Exception {

        JWTClaimsSet claims = withRoles(
                List.of("CLIENT", "DRIVER", "ADMIN")
        ).build();

        String token = ISSUER.signWithIncorrectKey(claims);

        assertRejected(endpoint, token, 401);
    }

    // ==================================================
    // JWT UTILITIES
    // ==================================================

    private JWTClaimsSet.Builder validClaims() {

        Instant now = Instant.now();

        return new JWTClaimsSet.Builder()
                .issuer(ISSUER.issuer())
                .subject("gateway-authorization-user")
                .audience("logiflow-api")
                .issueTime(Date.from(now.minusSeconds(120)))
                .notBeforeTime(Date.from(now.minusSeconds(120)))
                .expirationTime(Date.from(now.plusSeconds(600)))
                .claim("preferred_username", "test-user")
                .claim("scope", "openid profile email");
    }

    private JWTClaimsSet.Builder withRoles(
            List<String> roles
    ) {

        return validClaims()
                .claim("realm_access", Map.of("roles", roles));
    }

    // ==================================================
    // HTTP UTILITIES
    // ==================================================

    private HttpResponse<String> request(
            String endpoint,
            String token
    ) throws Exception {

        HttpRequest.Builder request = HttpRequest.newBuilder()
                .uri(URI.create(
                        "http://127.0.0.1:" + port + endpoint
                ))
                .timeout(Duration.ofSeconds(10))
                .GET();

        if (token != null) {
            request.header(
                    "Authorization",
                    "Bearer " + token
            );
        }

        return HTTP_CLIENT.send(
                request.build(),
                HttpResponse.BodyHandlers.ofString()
        );
    }

    private void assertForwarded(
            String endpoint,
            String token
    ) throws Exception {

        int before = BACKEND_REQUESTS.get();

        HttpResponse<String> response =
                request(endpoint, token);

        assertEquals(
                200,
                response.statusCode(),
                "Authorized request must return HTTP 200"
        );

        assertEquals(
                endpoint,
                response.body(),
                "Gateway must preserve the request path"
        );

        assertEquals(
                before + 1,
                BACKEND_REQUESTS.get(),
                "Authorized request must reach the backend exactly once"
        );

        assertTrue(
                Objects.equals(
                        "Bearer " + token,
                        LAST_AUTHORIZATION.get()
                ),
                "Gateway must preserve the Bearer token"
        );

        assertTrue(
                ISSUER.jwksRequestCount() > 0,
                "Gateway must retrieve the public signing key"
        );
    }

    private void assertRejected(
            String endpoint,
            String token,
            int expectedStatus
    ) throws Exception {

        int before = BACKEND_REQUESTS.get();

        HttpResponse<String> response =
                request(endpoint, token);

        // Verify HTTP status.

        assertEquals(
                expectedStatus,
                response.statusCode(),
                "Unexpected HTTP status for " + endpoint
        );

        // Verify that rejected requests never reach the backend.

        assertEquals(
                before,
                BACKEND_REQUESTS.get(),
                "Rejected request must never reach the backend"
        );

        // Verify the OAuth2 Bearer authentication challenge.

        if (expectedStatus == 401) {

            String challenge = response.headers()
                    .firstValue("WWW-Authenticate")
                    .orElse("");

            assertTrue(
                    challenge.startsWith("Bearer"),
                    "Unexpected WWW-Authenticate header: "
                            + challenge
            );

            if (token != null) {

                assertTrue(
                        challenge.contains("invalid_token"),
                        "Expected invalid_token in WWW-Authenticate: "
                                + challenge
                );

            } else {

                assertTrue(
                        !challenge.contains("invalid_token"),
                        "Missing token must not produce invalid_token: "
                                + challenge
                );
            }
        }

        // Verify the JSON content type.

        String contentType = response.headers()
                .firstValue("Content-Type")
                .orElse("");

        assertTrue(
                contentType.startsWith("application/json"),
                "Unexpected Content-Type: " + contentType
                        + " | Response body: " + response.body()
        );

        // Parse the standardized security error response.

        Map<String, Object> body =
                JSONObjectUtils.parse(response.body());

        // Verify the status field.

        assertEquals(
                expectedStatus,
                ((Number) body.get("status")).intValue(),
                "Unexpected JSON status field"
        );

        // Verify the error field.

        assertEquals(
                expectedStatus == 401
                        ? "UNAUTHORIZED"
                        : "FORBIDDEN",
                body.get("error"),
                "Unexpected JSON error field"
        );

        // Verify the message field.

        assertEquals(
                expectedStatus == 401
                        ? "Authentication required or invalid token"
                        : "Access denied",
                body.get("message"),
                "Unexpected JSON message field"
        );

        // Ensure that no additional information is exposed.

        assertEquals(
                3,
                body.size(),
                "Security error response must contain exactly three fields"
        );
    }

    // ==================================================
    // CLEANUP
    // ==================================================

    @AfterAll
    static void stopTestInfrastructure() {

        BACKEND.stop(0);

        ISSUER.close();
    }
}