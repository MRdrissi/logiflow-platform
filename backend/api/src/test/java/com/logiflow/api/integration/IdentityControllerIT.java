package com.logiflow.api.integration;

import com.logiflow.api.support.TestJwtIssuer;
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
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("security")
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.autoconfigure.exclude="
                        + "org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration",
                "spring.flyway.enabled=false",
                "eureka.client.enabled=false"
        }
)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class IdentityControllerIT {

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
    // IDENTITY ENDPOINT
    // ==================================================

    @ParameterizedTest
    @CsvSource({
            "client1, CLIENT",
            "driver1, DRIVER",
            "admin1, ADMIN"
    })
    void shouldReturnAuthenticatedIdentityAndRole(
            String username,
            String role
    ) throws Exception {

        JWTClaimsSet claims = withRoles(
                username,
                List.of(role)
        ).build();

        assertMe(claims, username, List.of(role));
    }

    @Test
    void shouldReturnSortedAndUniqueBusinessRoles()
            throws Exception {

        JWTClaimsSet claims = withRoles(
                "multi-role-user",
                List.of(
                        "DRIVER",
                        "CLIENT",
                        "ADMIN",
                        "CLIENT",
                        "ADMIN"
                )
        ).build();

        assertMe(
                claims,
                "multi-role-user",
                List.of("ADMIN", "CLIENT", "DRIVER")
        );
    }

    @Test
    void shouldExcludeTechnicalRolesAndScopes()
            throws Exception {

        JWTClaimsSet claims = withRoles(
                "client1",
                List.of(
                        "CLIENT",
                        "offline_access",
                        "uma_authorization",
                        "default-roles-smartdelivery",
                        "SUPER_ADMIN"
                )
        )
                .claim("scope", "openid profile email ADMIN")
                .build();

        assertMe(
                claims,
                "client1",
                List.of("CLIENT")
        );
    }

    @Test
    void shouldReturnEmptyRolesWhenRealmAccessIsAbsent()
            throws Exception {

        JWTClaimsSet claims =
                validClaims("user-without-role").build();

        assertMe(
                claims,
                "user-without-role",
                List.of()
        );
    }

    // ==================================================
    // AUTHORIZED ACCESS
    // ==================================================

    @ParameterizedTest
    @CsvSource({
            "/api/client/test, CLIENT, Client test endpoint",
            "/api/driver/test, DRIVER, Driver test endpoint",
            "/api/admin/test, ADMIN, Admin test endpoint"
    })
    void shouldExposeRoleValidationEndpoint(
            String endpoint,
            String role,
            String expectedMessage
    ) throws Exception {

        JWTClaimsSet claims = withRoles(
                "test-user",
                List.of(role)
        ).build();

        HttpResponse<String> response = request(
                endpoint,
                ISSUER.sign(claims)
        );

        assertEquals(
                200,
                response.statusCode(),
                "Authorized request must return HTTP 200"
        );

        assertEquals(
                Map.of("message", expectedMessage),
                JSONObjectUtils.parse(response.body())
        );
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
            "/api/admin/test, DRIVER"
    })
    void shouldRejectAccessWithIncorrectRole(
            String endpoint,
            String role
    ) throws Exception {

        JWTClaimsSet claims = withRoles(
                "test-user",
                List.of(role)
        ).build();

        assertRejected(
                endpoint,
                ISSUER.sign(claims),
                403
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "/api/client/test",
            "/api/driver/test",
            "/api/admin/test"
    })
    void shouldRejectAccessWithoutBusinessRole(
            String endpoint
    ) throws Exception {

        JWTClaimsSet claims = validClaims(
                "user-without-role"
        )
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

        JWTClaimsSet claims = withRoles(
                "multi-role-user",
                List.of("CLIENT", "DRIVER")
        ).build();

        String token = ISSUER.sign(claims);

        if (expectedStatus == 200) {

            HttpResponse<String> response =
                    request(endpoint, token);

            assertEquals(
                    200,
                    response.statusCode(),
                    "Authorized request must return HTTP 200"
            );

        } else {

            assertRejected(
                    endpoint,
                    token,
                    expectedStatus
            );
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
            "/api/admin/test"
    })
    void shouldRejectRequestWithoutToken(
            String endpoint
    ) throws Exception {

        assertRejected(
                endpoint,
                null,
                401
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "/api/me",
            "/api/client/test",
            "/api/driver/test",
            "/api/admin/test"
    })
    void shouldRejectMalformedToken(
            String endpoint
    ) throws Exception {

        assertRejected(
                endpoint,
                "invalid-token",
                401
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "/api/me",
            "/api/client/test",
            "/api/driver/test",
            "/api/admin/test"
    })
    void shouldRejectIncorrectSignature(
            String endpoint
    ) throws Exception {

        JWTClaimsSet claims = withRoles(
                "admin1",
                List.of("ADMIN")
        ).build();

        String token =
                ISSUER.signWithIncorrectKey(claims);

        assertRejected(
                endpoint,
                token,
                401
        );
    }

    // ==================================================
    // JWT UTILITIES
    // ==================================================

    private JWTClaimsSet.Builder validClaims(
            String username
    ) {

        Instant now = Instant.now();

        return new JWTClaimsSet.Builder()
                .issuer(ISSUER.issuer())
                .subject("subject-" + username)
                .audience("logiflow-api")
                .issueTime(Date.from(now.minusSeconds(120)))
                .notBeforeTime(Date.from(now.minusSeconds(120)))
                .expirationTime(Date.from(now.plusSeconds(600)))
                .claim("preferred_username", username)
                .claim("scope", "openid profile email");
    }

    private JWTClaimsSet.Builder withRoles(
            String username,
            List<String> roles
    ) {

        return validClaims(username)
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

    private void assertMe(
            JWTClaimsSet claims,
            String username,
            List<String> expectedRoles
    ) throws Exception {

        HttpResponse<String> response = request(
                "/api/me",
                ISSUER.sign(claims)
        );

        assertEquals(
                200,
                response.statusCode()
        );

        assertEquals(
                Map.of(
                        "subject", "subject-" + username,
                        "username", username,
                        "roles", expectedRoles
                ),
                JSONObjectUtils.parse(response.body())
        );

        assertTrue(
                ISSUER.jwksRequestCount() > 0,
                "Backend must retrieve the public signing key"
        );
    }

    private void assertRejected(
            String endpoint,
            String token,
            int expectedStatus
    ) throws Exception {

        HttpResponse<String> response =
                request(endpoint, token);

        // Verify HTTP status.

        assertEquals(
                expectedStatus,
                response.statusCode(),
                "Unexpected HTTP status for " + endpoint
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
    static void stopIssuer() {

        ISSUER.close();
    }
}