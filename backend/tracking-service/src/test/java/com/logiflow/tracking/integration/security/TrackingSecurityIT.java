package com.logiflow.tracking.integration.security;

import com.logiflow.tracking.support.TestJwtIssuer;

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
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionOperations;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

// The boundary of the service itself, without the Gateway. The mocked database is empty.
@Tag("security")
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.autoconfigure.exclude="
                        + "org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration",
                "spring.flyway.enabled=false",
                "spring.datasource.password=unused",
                "eureka.client.enabled=false",
                "logiflow.tracking.enabled=false"
        }
)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class TrackingSecurityIT {

    private static final String ID = "a18a512b-7f91-44ac-8f07-c5e29e2db311";
    private static final String POSITIONS = "/api/tracking/me/positions";
    private static final String BATCH = """
            {"positions": [{"measuredAt": "2026-01-11T09:56:00Z", "latitude": 33.957, "longitude": -6.87}]}
            """;
    private static final TestJwtIssuer ISSUER = new TestJwtIssuer();

    @LocalServerPort
    private int port;

    @MockitoBean
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private TransactionOperations transactions;

    @DynamicPropertySource
    static void configureJwtEndpoints(DynamicPropertyRegistry registry) {
        registry.add("spring.security.oauth2.resourceserver.jwt.issuer-uri", ISSUER::issuer);
        registry.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri", ISSUER::jwksUri);
    }

    @AfterAll
    static void stopIssuer() {
        ISSUER.close();
    }

    private HttpResponse<String> call(String path, String role, String body) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json");
        if (role != null) {
            request.header("Authorization", "Bearer " + ISSUER.sign(new JWTClaimsSet.Builder()
                    .subject("account-1").issuer(ISSUER.issuer()).audience("logiflow-api")
                    .issueTime(new Date()).expirationTime(Date.from(Instant.now().plusSeconds(300)))
                    .claim("realm_access", Map.of("roles", List.of(role))).build()));
        }
        if (body != null) {
            request.POST(HttpRequest.BodyPublishers.ofString(body));
        }
        return HttpClient.newHttpClient().send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    @ParameterizedTest
    @CsvSource({
            "/api/tracking/me/positions, CLIENT", "/api/tracking/me/positions, ADMIN",
            "/api/tracking/deliveries/" + ID + ", DRIVER",
            "/api/tracking/drivers/" + ID + "/tour, CLIENT",
            "/api/tracking/drivers/" + ID + "/tour, DRIVER"
    })
    void refusesTheOtherRoles(String path, String role) throws Exception {
        assertEquals(403, call(path, role, path.equals(POSITIONS) ? BATCH : null).statusCode());
        assertEquals(401, call(path, null, null).statusCode());
    }

    @ParameterizedTest
    @CsvSource({
            "/api/tracking/deliveries/" + ID + ", CLIENT", "/api/tracking/deliveries/" + ID + ", ADMIN",
            "/api/tracking/drivers/" + ID + "/tour, ADMIN"
    })
    void anAllowedRoleReachesTheData(String path, String role) throws Exception {
        var response = call(path, role, null);
        assertEquals(404, response.statusCode());
        assertTrue(response.body().contains("TRACKING_NOT_FOUND"));
    }

    @Test
    void aDriverWithoutTourSendsNothingUseful() throws Exception {
        when(transactions.execute(any())).thenAnswer(call ->
                call.<TransactionCallback<?>>getArgument(0).doInTransaction(new SimpleTransactionStatus()));
        var response = call(POSITIONS, "DRIVER", BATCH);
        assertEquals(200, response.statusCode(), response.body());
        assertTrue(response.body().contains("\"reason\":\"OUTSIDE_TOUR\""), response.body());
        assertTrue(response.body().contains("\"measuredAt\":\"2026-01-11T09:56:00Z\""), response.body());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{}", "{\"positions\": []}", "{\"positions\": [null]}",
            "{\"positions\": [{\"latitude\": 1, \"longitude\": 1}]}",
            "{\"driverId\": \"" + ID + "\", \"positions\": []}"
    })
    void refusesAnIncompleteBatch(String body) throws Exception {
        var response = call(POSITIONS, "DRIVER", body);
        assertEquals(400, response.statusCode());
        assertTrue(response.body().contains("VALIDATION_ERROR"));
    }
}
