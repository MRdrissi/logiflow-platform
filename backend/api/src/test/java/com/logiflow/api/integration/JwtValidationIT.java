package com.logiflow.api.integration;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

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
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Exercises the production security chain and Boot's auto-configured JWT decoder
 * over HTTP. Only the issuer and JWKS URL are redirected to local test infrastructure;
 * the expected audience is deliberately read from production application.properties.
 *
 * Run with: ./mvnw -Dtest=JwtValidationIT test
 */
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
class JwtValidationIT {

    private static final String EXPECTED_AUDIENCE = "logiflow-api";
    private static final RSAKey SIGNING_KEY = generateKey("jwt-validation-key");
    private static final RSAKey WRONG_SIGNING_KEY = generateKey("wrong-signing-key");
    private static final AtomicInteger JWKS_REQUESTS = new AtomicInteger();
    private static final HttpServer JWKS_SERVER = startJwksServer();
    private static final String ISSUER = "http://127.0.0.1:"
            + JWKS_SERVER.getAddress().getPort() + "/realms/test";
    private static final HttpClient HTTP_CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    @LocalServerPort
    private int port;

    // Isolate Oracle only; JwtDecoder and the security chain remain real.
    @MockitoBean
    private JdbcTemplate jdbcTemplate;

    private Instant now;
    private JWTClaimsSet validClaims;

    @DynamicPropertySource
    static void configureJwtEndpoints(DynamicPropertyRegistry registry) {
        registry.add("spring.security.oauth2.resourceserver.jwt.issuer-uri", () -> ISSUER);
        registry.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri",
                () -> ISSUER + "/protocol/openid-connect/certs");
        // Do not override audiences: these tests must detect production misconfiguration.
    }

    @BeforeEach
    void prepareValidClaims() {
        now = Instant.now();
        validClaims = new JWTClaimsSet.Builder()
                .issuer(ISSUER)
                .subject("jwt-validation-user")
                .audience(EXPECTED_AUDIENCE)
                .issueTime(Date.from(now.minusSeconds(1200)))
                .notBeforeTime(Date.from(now.minusSeconds(600)))
                .expirationTime(Date.from(now.plusSeconds(600)))
                .build();
    }

    @Test
    void shouldAcceptValidJwt() throws Exception {
        assertStatus(200, validClaims, SIGNING_KEY);
    }

    @Test
    void shouldRejectIncorrectSignature() throws Exception {
        // Keep the advertised kid and all claims valid: only the signing key changes.
        assertStatus(401, validClaims, WRONG_SIGNING_KEY);
    }

    @Test
    void shouldRejectIncorrectIssuer() throws Exception {
        JWTClaimsSet claims = new JWTClaimsSet.Builder(validClaims)
                .issuer(ISSUER + "-other")
                .build();
        assertStatus(401, claims, SIGNING_KEY);
    }

    @Test
    void shouldRejectIncorrectAudience() throws Exception {
        JWTClaimsSet claims = new JWTClaimsSet.Builder(validClaims)
                .audience("another-api")
                .build();
        assertStatus(401, claims, SIGNING_KEY);
    }

    @Test
    void shouldRejectMissingAudience() throws Exception {
        JWTClaimsSet claims = new JWTClaimsSet.Builder(validClaims)
                .claim("aud", null)
                .build();
        assertStatus(401, claims, SIGNING_KEY);
    }

    @Test
    void shouldRejectExpiredJwtBeyondClockSkew() throws Exception {
        // Five minutes exceeds the default 60-second skew. iat and nbf remain before exp.
        JWTClaimsSet claims = new JWTClaimsSet.Builder(validClaims)
                .expirationTime(Date.from(now.minusSeconds(300)))
                .build();
        assertStatus(401, claims, SIGNING_KEY);
    }

    @Test
    void shouldRejectFutureNotBeforeBeyondClockSkew() throws Exception {
        // Five minutes exceeds the default 60-second skew, while exp is still after nbf.
        JWTClaimsSet claims = new JWTClaimsSet.Builder(validClaims)
                .notBeforeTime(Date.from(now.plusSeconds(300)))
                .build();
        assertStatus(401, claims, SIGNING_KEY);
    }

    @Test
    void shouldAcceptMultipleAudiencesIncludingLogiflowApi() throws Exception {
        JWTClaimsSet claims = new JWTClaimsSet.Builder(validClaims)
                .audience(List.of("account", EXPECTED_AUDIENCE, "another-api"))
                .build();
        assertStatus(200, claims, SIGNING_KEY);
    }

    @Test
    void shouldRetrievePublicSigningKeyOverHttp() throws Exception {
        assertStatus(200, validClaims, SIGNING_KEY);
        // The real decoder can cache keys across methods. The cumulative count makes
        // this assertion independent of test order without requiring a second fetch.
        assertTrue(JWKS_REQUESTS.get() > 0,
                "The decoder must have fetched the public key from the local JWKS endpoint");
    }

    private void assertStatus(int expectedStatus, JWTClaimsSet claims, RSAKey signingKey)
            throws Exception {
        SignedJWT jwt = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.RS256)
                        .type(JOSEObjectType.JWT)
                        .keyID(SIGNING_KEY.getKeyID())
                        .build(),
                claims
        );
        jwt.sign(new RSASSASigner(signingKey));

        // Even on a public health endpoint, a supplied Bearer token must be validated.
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + "/actuator/health"))
                .header("Authorization", "Bearer " + jwt.serialize())
                .timeout(Duration.ofSeconds(10))
                .GET()
                .build();
        HttpResponse<String> response = HTTP_CLIENT.send(
                request, HttpResponse.BodyHandlers.ofString());

        assertEquals(expectedStatus, response.statusCode());
        if (expectedStatus == 401) {
            assertTrue(response.headers().firstValue("WWW-Authenticate")
                            .orElse("").contains("invalid_token"),
                    "The request must be rejected by Bearer token authentication");
        }
    }

    private static RSAKey generateKey(String keyId) {
        try {
            return new RSAKeyGenerator(2048).keyID(keyId).generate();
        } catch (JOSEException e) {
            throw new IllegalStateException("Cannot generate test RSA key", e);
        }
    }

    private static HttpServer startJwksServer() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            byte[] publicJwks = new JWKSet(SIGNING_KEY.toPublicJWK())
                    .toString().getBytes(StandardCharsets.UTF_8);
            server.createContext("/realms/test/protocol/openid-connect/certs", exchange -> {
                try {
                    JWKS_REQUESTS.incrementAndGet();
                    exchange.getResponseHeaders().set("Content-Type", "application/json");
                    exchange.sendResponseHeaders(200, publicJwks.length);
                    try (var body = exchange.getResponseBody()) {
                        body.write(publicJwks);
                    }
                } finally {
                    exchange.close();
                }
            });
            server.start();
            return server;
        } catch (IOException e) {
            throw new IllegalStateException("Cannot start local JWKS server", e);
        }
    }

    @AfterAll
    static void stopJwksServer() {
        JWKS_SERVER.stop(0);
    }
}