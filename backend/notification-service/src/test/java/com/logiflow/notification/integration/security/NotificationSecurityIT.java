package com.logiflow.notification.integration.security;

import com.logiflow.notification.support.TestJwtIssuer;

import com.nimbusds.jose.util.JSONObjectUtils;
import com.nimbusds.jwt.JWTClaimsSet;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

/**
 * Validates the Notification Service security boundary independently of the
 * Gateway, using locally signed JWTs and a local JWKS endpoint.
 */
@Tag("security")
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.autoconfigure.exclude="
                        + "org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration",
                "spring.flyway.enabled=false",
                "spring.datasource.password=unused",
                "eureka.client.enabled=false",
                "logiflow.notifications.enabled=false"
        }
)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class NotificationSecurityIT {

    private static final String HISTORY =
            "/api/notifications/history";

    private static final TestJwtIssuer ISSUER =
            new TestJwtIssuer();

    private static final HttpClient HTTP_CLIENT =
            HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(5))
                    .build();

    @LocalServerPort
    private int port;

    @MockitoBean
    private JdbcTemplate jdbcTemplate;

    // ==================================================
    // TEST INFRASTRUCTURE
    // ==================================================

    @DynamicPropertySource
    static void configureJwtEndpoints(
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
    }

    // ==================================================
    // AUTHORIZED ACCESS
    // ==================================================

    @Test
    void shouldAllowAdmin() throws Exception {

        when(jdbcTemplate.queryForObject(anyString(), eq(Long.class), any(Object[].class)))
                .thenReturn(0L);

        HttpResponse<String> response = request(
                HISTORY,
                ISSUER.sign(withRoles(List.of("ADMIN")).build())
        );

        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("\"totalElements\":0"));

        assertTrue(
                ISSUER.jwksRequestCount() > 0,
                "Service must retrieve the public signing key"
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {"?size=101", "?page=-1", "?status=LOST", "?deliveryId=1"})
    void shouldRejectInvalidFilter(String query) throws Exception {

        HttpResponse<String> response = request(
                HISTORY + query,
                ISSUER.sign(withRoles(List.of("ADMIN")).build())
        );

        assertEquals(400, response.statusCode());
        assertTrue(response.body().contains("VALIDATION_ERROR"));
    }

    @Test
    void shouldPermitHealthWithoutToken() throws Exception {

        HttpResponse<String> response =
                request("/actuator/health", null);

        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("\"status\":\"UP\""));
    }

    // ==================================================
    // FORBIDDEN ACCESS
    // ==================================================

    @ParameterizedTest
    @CsvSource({
            "/api/notifications/history, DRIVER",
            "/api/notifications/history, CLIENT"
    })
    void shouldRejectIncorrectRole(String endpoint, String role)
            throws Exception {

        assertRejected(
                endpoint,
                ISSUER.sign(withRoles(List.of(role)).build()),
                403
        );
    }

    @Test
    void shouldRejectTokenWithoutBusinessRole() throws Exception {

        // Scopes and technical roles never grant business access.
        JWTClaimsSet claims = withRoles(List.of(
                "offline_access",
                "uma_authorization",
                "default-roles-smartdelivery"
        ))
                .claim("scope", "openid DRIVER ADMIN")
                .build();

        assertRejected(
                HISTORY,
                ISSUER.sign(claims),
                403
        );
    }

    // ==================================================
    // AUTHENTICATION FAILURES
    // ==================================================

    @Test
    void shouldRejectRequestWithoutToken() throws Exception {
        assertRejected(HISTORY, null, 401);
    }

    @Test
    void shouldRejectMalformedToken() throws Exception {
        assertRejected(HISTORY, "invalid-token", 401);
    }

    @Test
    void shouldRejectIncorrectSignature() throws Exception {

        assertRejected(
                HISTORY,
                ISSUER.signWithIncorrectKey(
                        withRoles(List.of("ADMIN")).build()
                ),
                401
        );
    }

    @Test
    void shouldRejectIncorrectIssuer() throws Exception {

        JWTClaimsSet claims = withRoles(List.of("ADMIN"))
                .issuer("http://127.0.0.1:1/realms/other")
                .build();

        assertRejected(HISTORY, ISSUER.sign(claims), 401);
    }

    @Test
    void shouldRejectMissingApiAudience() throws Exception {

        JWTClaimsSet claims = withRoles(List.of("ADMIN"))
                .audience("account")
                .build();

        assertRejected(HISTORY, ISSUER.sign(claims), 401);
    }

    @Test
    void shouldRejectExpiredToken() throws Exception {

        Instant now = Instant.now();

        JWTClaimsSet claims = withRoles(List.of("ADMIN"))
                .issueTime(Date.from(now.minusSeconds(3600)))
                .notBeforeTime(Date.from(now.minusSeconds(3600)))
                .expirationTime(Date.from(now.minusSeconds(600)))
                .build();

        assertRejected(HISTORY, ISSUER.sign(claims), 401);
    }

    // ==================================================
    // INTERNAL ENDPOINTS
    // ==================================================

    @ParameterizedTest
    @ValueSource(strings = {
            "/actuator/info",
            "/actuator/env",
            "/actuator/beans"
    })
    void shouldNotExposeOtherActuatorEndpoints(String endpoint)
            throws Exception {

        // Anonymous callers are rejected before any endpoint lookup.
        assertRejected(endpoint, null, 401);

        // Authenticated callers still cannot reach unexposed endpoints.
        HttpResponse<String> response = request(
                endpoint,
                ISSUER.sign(withRoles(List.of("ADMIN")).build())
        );

        assertEquals(404, response.statusCode());
        assertFalse(response.body().contains("propertySources"));
    }

    // ==================================================
    // JWT UTILITIES
    // ==================================================

    private JWTClaimsSet.Builder withRoles(List<String> roles) {

        Instant now = Instant.now();

        return new JWTClaimsSet.Builder()
                .issuer(ISSUER.issuer())
                .subject("subject-driver-test")
                .audience("logiflow-api")
                .issueTime(Date.from(now.minusSeconds(120)))
                .notBeforeTime(Date.from(now.minusSeconds(120)))
                .expirationTime(Date.from(now.plusSeconds(600)))
                .claim("preferred_username", "driver-test")
                .claim("scope", "openid profile email")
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
                .uri(URI.create("http://127.0.0.1:" + port + endpoint))
                .timeout(Duration.ofSeconds(10))
                .GET();

        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }

        return HTTP_CLIENT.send(
                request.build(),
                HttpResponse.BodyHandlers.ofString()
        );
    }

    private void assertRejected(
            String endpoint,
            String token,
            int expectedStatus
    ) throws Exception {

        HttpResponse<String> response = request(endpoint, token);

        assertEquals(
                expectedStatus,
                response.statusCode(),
                "Unexpected HTTP status for " + endpoint
        );

        if (expectedStatus == 401) {

            String challenge = response.headers()
                    .firstValue("WWW-Authenticate")
                    .orElse("");

            assertTrue(
                    challenge.startsWith("Bearer"),
                    "Unexpected WWW-Authenticate header: " + challenge
            );

            assertEquals(
                    token != null,
                    challenge.contains("invalid_token"),
                    "Unexpected invalid_token challenge: " + challenge
            );
        }

        String contentType = response.headers()
                .firstValue("Content-Type")
                .orElse("");

        assertTrue(
                contentType.startsWith("application/json"),
                "Unexpected Content-Type: " + contentType
        );

        Map<String, Object> body =
                JSONObjectUtils.parse(response.body());

        assertEquals(
                expectedStatus,
                ((Number) body.get("status")).intValue()
        );

        assertEquals(
                expectedStatus == 401 ? "UNAUTHORIZED" : "FORBIDDEN",
                body.get("error")
        );

        assertEquals(
                expectedStatus == 401
                        ? "Authentication required or invalid token"
                        : "Access denied",
                body.get("message")
        );

        // No additional information is exposed.
        assertEquals(3, body.size());
    }

    // ==================================================
    // CLEANUP
    // ==================================================

    @AfterAll
    static void stopIssuer() {
        ISSUER.close();
    }
}
