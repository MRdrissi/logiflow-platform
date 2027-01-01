package com.logiflow.driver.integration.security;

import com.logiflow.driver.support.TestJwtIssuer;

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
import org.springframework.transaction.support.TransactionOperations;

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

/**
 * Validates the Driver Service security boundary independently of the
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
                "eureka.client.enabled=false"
        }
)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class DriverSecurityIT {

    private static final String DISCOVERY_ENDPOINT =
            "/api/drivers/discovery/test";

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

    // Spring creates it only with a data source.
    @MockitoBean
    private TransactionOperations transactions;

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

        HttpResponse<String> response = request(
                DISCOVERY_ENDPOINT,
                ISSUER.sign(withRoles(List.of("ADMIN")).build())
        );

        assertEquals(200, response.statusCode());

        assertEquals(
                Map.of("service", "driver-service", "status", "OK"),
                JSONObjectUtils.parse(response.body())
        );

        assertTrue(
                ISSUER.jwksRequestCount() > 0,
                "Service must retrieve the public signing key"
        );
    }

    // The mocked database is empty: this error proves that the driver
    // passes the security rules.
    @ParameterizedTest
    @ValueSource(strings = {
            "/api/drivers/me", "/api/drivers/me/missions", "/api/drivers/me/route",
            "/api/drivers/me/transfers", "/api/drivers/me/history", "/api/drivers/me/incidents",
            "/api/drivers/me/history/a18a512b-7f91-44ac-8f07-c5e29e2db311",
            "/api/drivers/me/incidents/a18a512b-7f91-44ac-8f07-c5e29e2db311"
    })
    void shouldLetDriverReachOwnData(String endpoint) throws Exception {

        HttpResponse<String> response = request(
                endpoint,
                ISSUER.sign(withRoles(List.of("DRIVER")).build())
        );

        assertEquals(404, response.statusCode());
        assertTrue(response.body().contains("DRIVER_NOT_FOUND"));
    }

    // Shift operations accept POST only: 405 proves that the driver passes the security rules.
    @Test
    void shouldLetDriverReachShiftPath() throws Exception {

        HttpResponse<String> response = request(
                "/api/drivers/me/shift/start",
                ISSUER.sign(withRoles(List.of("DRIVER")).build())
        );

        assertEquals(405, response.statusCode());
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
            "/api/drivers/discovery/test, DRIVER",
            "/api/drivers/discovery/test, CLIENT",
            "/api/drivers, DRIVER",
            "/api/drivers, CLIENT",
            "/api/drivers/5d0c4f0e-3f0b-4a53-9d0e-0b8f5a4c7e21, DRIVER",
            "/api/drivers/5d0c4f0e-3f0b-4a53-9d0e-0b8f5a4c7e21, CLIENT",
            "/api/drivers/unassigned-deliveries, DRIVER",
            "/api/drivers/delayed-returns, DRIVER",
            "/api/drivers/unassigned-deliveries, CLIENT",
            "/api/drivers/routes/a18a512b-7f91-44ac-8f07-c5e29e2db311, DRIVER",
            "/api/drivers/routes/a18a512b-7f91-44ac-8f07-c5e29e2db311, CLIENT",
            "/api/drivers/me, ADMIN",
            "/api/drivers/me, CLIENT",
            "/api/drivers/me/shift/start, ADMIN",
            "/api/drivers/me/shift/end, CLIENT",
            "/api/drivers/me/missions, ADMIN",
            "/api/drivers/me/missions, CLIENT",
            "/api/drivers/me/missions/a18a512b-7f91-44ac-8f07-c5e29e2db311/start-pickup, ADMIN",
            "/api/drivers/me/missions/a18a512b-7f91-44ac-8f07-c5e29e2db311/start-pickup, CLIENT",
            "/api/drivers/me/missions/a18a512b-7f91-44ac-8f07-c5e29e2db311/start-drop-off, ADMIN",
            "/api/drivers/me/missions/a18a512b-7f91-44ac-8f07-c5e29e2db311/start-return, ADMIN",
            "/api/drivers/me/missions/a18a512b-7f91-44ac-8f07-c5e29e2db311/start-drop-off, CLIENT",
            "/api/drivers/me/incidents, ADMIN",
            "/api/drivers/me/incidents, CLIENT",
            "/api/drivers/incidents, DRIVER",
            "/api/drivers/incidents, CLIENT",
            "/api/drivers/incidents/a18a512b-7f91-44ac-8f07-c5e29e2db311, DRIVER",
            "/api/drivers/me/history, ADMIN",
            "/api/drivers/me/history, CLIENT",
            "/api/drivers/me/transfers, ADMIN",
            "/api/drivers/me/transfers, CLIENT",
            "/api/drivers/me/transfers/a18a512b-7f91-44ac-8f07-c5e29e2db311/confirm-handover, ADMIN",
            "/api/drivers/me/transfers/a18a512b-7f91-44ac-8f07-c5e29e2db311/confirm-receipt, CLIENT",
            "/api/drivers/me/route, ADMIN",
            "/api/drivers/me/routes/RT-038, CLIENT"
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
                DISCOVERY_ENDPOINT,
                ISSUER.sign(claims),
                403
        );
    }

    // ==================================================
    // AUTHENTICATION FAILURES
    // ==================================================

    @Test
    void shouldRejectRequestWithoutToken() throws Exception {
        assertRejected(DISCOVERY_ENDPOINT, null, 401);
    }

    @Test
    void shouldRejectMalformedToken() throws Exception {
        assertRejected(DISCOVERY_ENDPOINT, "invalid-token", 401);
    }

    @Test
    void shouldRejectIncorrectSignature() throws Exception {

        assertRejected(
                DISCOVERY_ENDPOINT,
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

        assertRejected(DISCOVERY_ENDPOINT, ISSUER.sign(claims), 401);
    }

    @Test
    void shouldRejectMissingApiAudience() throws Exception {

        JWTClaimsSet claims = withRoles(List.of("ADMIN"))
                .audience("account")
                .build();

        assertRejected(DISCOVERY_ENDPOINT, ISSUER.sign(claims), 401);
    }

    @Test
    void shouldRejectExpiredToken() throws Exception {

        Instant now = Instant.now();

        JWTClaimsSet claims = withRoles(List.of("ADMIN"))
                .issueTime(Date.from(now.minusSeconds(3600)))
                .notBeforeTime(Date.from(now.minusSeconds(3600)))
                .expirationTime(Date.from(now.minusSeconds(600)))
                .build();

        assertRejected(DISCOVERY_ENDPOINT, ISSUER.sign(claims), 401);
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
