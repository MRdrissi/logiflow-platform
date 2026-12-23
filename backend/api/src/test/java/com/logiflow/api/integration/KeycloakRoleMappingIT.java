package com.logiflow.api.integration;

import com.logiflow.api.support.TestJwtIssuer;
import com.nimbusds.jwt.JWTClaimsSet;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.FactorGrantedAuthority;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Observes authorities produced by the production Servlet security chain. */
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
@Import(KeycloakRoleMappingIT.AuthoritiesEndpoint.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class KeycloakRoleMappingIT {

    private static final String ENDPOINT = "/test/security/authorities";
    private static final TestJwtIssuer ISSUER = new TestJwtIssuer();
    private static final HttpClient HTTP_CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    @LocalServerPort
    private int port;

    // Only Oracle is isolated; the decoder and authentication converter remain real.
    @MockitoBean
    private JdbcTemplate jdbcTemplate;

    @DynamicPropertySource
    static void configureJwtEndpoints(DynamicPropertyRegistry registry) {
        registry.add("spring.security.oauth2.resourceserver.jwt.issuer-uri", ISSUER::issuer);
        registry.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri", ISSUER::jwksUri);
        // Keep the audience requirement from production application.properties.
    }

    @ParameterizedTest
    @ValueSource(strings = {"CLIENT", "DRIVER", "ADMIN"})
    void shouldExposeEachBusinessRoleFromAuthenticatedJwt(String role) throws Exception {
        assertAuthorities(withRoles(List.of(role)).build(),
                "ROLE_" + role, "SCOPE_openid", "SCOPE_delivery:read");
    }

    @Test
    void shouldCombineRolesAndScopesWithoutDuplicatesOrTechnicalRoles() throws Exception {
        JWTClaimsSet claims = withRoles(List.of(
                "DRIVER", "ADMIN", "CLIENT", "ADMIN", "CLIENT",
                "offline_access", "uma_authorization", "default-roles-smartdelivery",
                "SUPER_ADMIN", "client", "ROLE_ADMIN"))
                .claim("scope", "openid delivery:read openid")
                .build();
        assertAuthorities(claims,
                "ROLE_CLIENT", "ROLE_DRIVER", "ROLE_ADMIN",
                "SCOPE_openid", "SCOPE_delivery:read");
    }

    @Test
    void shouldAuthenticateWithoutBusinessAuthoritiesForUnknownAndTechnicalRoles()
            throws Exception {
        assertAuthorities(withRoles(List.of(
                "SUPER_ADMIN", "offline_access", "uma_authorization",
                "default-roles-smartdelivery")).build(),
                "SCOPE_openid", "SCOPE_delivery:read");
    }

    @Test
    void shouldPreserveScopesWhenRealmAccessIsAbsent() throws Exception {
        assertAuthorities(validClaims().build(), "SCOPE_openid", "SCOPE_delivery:read");
    }

    @Test
    void shouldPreserveScopesWhenRealmAccessIsMalformed() throws Exception {
        assertAuthorities(validClaims().claim("realm_access", "ADMIN").build(),
                "SCOPE_openid", "SCOPE_delivery:read");
    }

    @Test
    void shouldPreserveScopesWhenRolesAreMalformed() throws Exception {
        assertAuthorities(validClaims()
                        .claim("realm_access", Map.of("roles", "ADMIN")).build(),
                "SCOPE_openid", "SCOPE_delivery:read");
    }

    @Test
    void shouldIgnoreNonTextualRolesAfterRealJwtDecoding() throws Exception {
        assertAuthorities(withRoles(Arrays.asList(
                        42, true, null, Map.of("name", "ADMIN"), List.of("DRIVER"), "CLIENT")).build(),
                "ROLE_CLIENT", "SCOPE_openid", "SCOPE_delivery:read");
    }

    @Test
    void shouldPreserveScpCollectionAlongsideBusinessRole() throws Exception {
        assertAuthorities(withRoles(List.of("DRIVER"))
                        .claim("scope", null)
                        .claim("scp", List.of("openid", "delivery:write")).build(),
                "ROLE_DRIVER", "SCOPE_openid", "SCOPE_delivery:write");
    }

    @Test
    void shouldRejectRequestWithoutBearerToken() throws Exception {
        assertEquals(401, request(null).statusCode());
    }

    @Test
    void shouldRejectWrongAudienceEvenWithAdminRole() throws Exception {
        JWTClaimsSet claims = withRoles(List.of("ADMIN")).audience("another-api").build();
        assertInvalidToken(ISSUER.sign(claims));
    }

    @Test
    void shouldRejectWrongSignatureEvenWithAdminRole() throws Exception {
        assertInvalidToken(ISSUER.signWithIncorrectKey(withRoles(List.of("ADMIN")).build()));
    }

    private JWTClaimsSet.Builder validClaims() {
        Instant now = Instant.now();
        return new JWTClaimsSet.Builder()
                .issuer(ISSUER.issuer())
                .subject("role-mapping-user")
                .audience("logiflow-api")
                .issueTime(Date.from(now.minusSeconds(120)))
                .notBeforeTime(Date.from(now.minusSeconds(120)))
                .expirationTime(Date.from(now.plusSeconds(600)))
                .claim("scope", "openid delivery:read");
    }

    private JWTClaimsSet.Builder withRoles(List<?> roles) {
        return validClaims().claim("realm_access", Map.of("roles", roles));
    }

    private void assertAuthorities(JWTClaimsSet claims, String... expected) throws Exception {
        HttpResponse<String> response = request(ISSUER.sign(claims));
        assertEquals(200, response.statusCode());
        // Spring Security 7 adds its Bearer factor in JwtAuthenticationConverter.
        List<String> expectedAuthorities = Stream.concat(
                        Stream.of(FactorGrantedAuthority.BEARER_AUTHORITY), Arrays.stream(expected))
                .sorted().toList();
        assertEquals(expectedAuthorities, response.body().lines().toList());
        assertTrue(ISSUER.jwksRequestCount() > 0,
                "Authentication must fetch the public signing key over HTTP");
    }

    private void assertInvalidToken(String token) throws Exception {
        HttpResponse<String> response = request(token);
        assertEquals(401, response.statusCode());
        assertTrue(response.headers().firstValue("WWW-Authenticate")
                .orElse("").contains("invalid_token"));
    }

    private HttpResponse<String> request(String token) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + ENDPOINT))
                .timeout(Duration.ofSeconds(10))
                .GET();
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        return HTTP_CLIENT.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    @AfterAll
    static void stopIssuer() {
        ISSUER.close();
    }

    // Excluded from component scanning; imported only into this test's context.
    @TestComponent
    @RestController
    static class AuthoritiesEndpoint {

        @GetMapping(value = ENDPOINT, produces = "text/plain")
        public String authorities(Authentication authentication) {
            return authentication.getAuthorities().stream()
                    .map(GrantedAuthority::getAuthority)
                    .sorted()
                    .collect(Collectors.joining("\n"));
        }
    }
}
