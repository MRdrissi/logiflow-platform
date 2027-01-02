package com.logiflow.tracking.integration.security;

import com.logiflow.tracking.application.live.LiveQueries;
import com.logiflow.tracking.controller.stream.LiveStreams;
import com.logiflow.tracking.domain.TrackingNotFoundException;
import com.logiflow.tracking.domain.model.DeliveryTracking;
import com.logiflow.tracking.domain.model.DeliveryTracking.Status;
import com.logiflow.tracking.dto.view.DeliveryView;
import com.logiflow.tracking.support.TestJwtIssuer;

import com.nimbusds.jwt.JWTClaimsSet;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionOperations;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.when;

// Who may open a stream, what it contains, and how it ends.
@Tag("security")
@Timeout(30)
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
class StreamSecurityIT {

    private static final UUID ID = UUID.fromString("a18a512b-7f91-44ac-8f07-c5e29e2db311");
    private static final String DELIVERY = "/api/tracking/deliveries/a18a512b-7f91-44ac-8f07-c5e29e2db311/stream";
    private static final TestJwtIssuer ISSUER = new TestJwtIssuer();

    @LocalServerPort
    private int port;

    @Autowired
    private LiveStreams streams;

    @MockitoBean
    private LiveQueries queries;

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

    @BeforeEach
    void theDeliveryOfOneClient() {
        when(queries.delivery(any(), any(), anyBoolean())).thenThrow(new TrackingNotFoundException());
        show(Status.WAITING);
    }

    private void show(Status status) {
        org.mockito.Mockito.doReturn(DeliveryView.of(new DeliveryTracking(ID, status, null), null, null))
                .when(queries).delivery(ID, "owner", false);
    }

    private HttpResponse<InputStream> open(String path, String role, String account, int seconds) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Accept", "text/event-stream");
        if (role != null) {
            request.header("Authorization", "Bearer " + ISSUER.sign(new JWTClaimsSet.Builder()
                    .subject(account).issuer(ISSUER.issuer()).audience("logiflow-api").issueTime(new Date())
                    .expirationTime(Date.from(Instant.now().plusSeconds(seconds)))
                    .claim("realm_access", Map.of("roles", List.of(role))).build()));
        }
        return HttpClient.newHttpClient().send(request.build(), HttpResponse.BodyHandlers.ofInputStream());
    }

    private static BufferedReader reader(HttpResponse<InputStream> response) {
        return new BufferedReader(new InputStreamReader(response.body(), StandardCharsets.UTF_8));
    }

    private static String nextData(BufferedReader reader) throws IOException {
        for (String line = reader.readLine(); line != null; line = reader.readLine()) {
            if (line.startsWith("data:")) {
                return line.substring(5).strip();
            }
        }
        return null;
    }

    @ParameterizedTest
    @CsvSource({
            DELIVERY + ", DRIVER", "/api/tracking/me/stream, CLIENT", "/api/tracking/me/stream, ADMIN",
            "/api/tracking/tours/stream, CLIENT", "/api/tracking/tours/stream, DRIVER"
    })
    void refusesTheOtherRoles(String path, String role) throws Exception {
        assertEquals(403, open(path, role, "owner", 300).statusCode());
        assertEquals(401, open(path, null, null, 0).statusCode());
    }

    @ParameterizedTest
    @CsvSource({"/api/tracking/me/stream, DRIVER, null", "/api/tracking/tours/stream, ADMIN, []"})
    void eachRoleOpensItsOwnStream(String path, String role, String expected) throws Exception {
        try (var reader = reader(open(path, role, "account", 300))) {
            assertEquals(expected, nextData(reader));
        }
    }

    @Test
    void theDeliveryOfAnotherClientDoesNotExist() throws Exception {
        var refused = open(DELIVERY, "CLIENT", "another", 300);
        assertEquals(404, refused.statusCode());
        assertTrue(new String(refused.body().readAllBytes(), StandardCharsets.UTF_8).contains("TRACKING_NOT_FOUND"));
    }

    @Test
    void theChangesArriveWithoutANewRequestAndANewConnectionStartsFromTheCurrentState() throws Exception {
        try (var reader = reader(open(DELIVERY, "CLIENT", "owner", 300))) {
            assertTrue(nextData(reader).contains("\"status\":\"WAITING\""));
            streams.broadcast();
            show(Status.ACTIVE);
            streams.broadcast();
            assertTrue(nextData(reader).contains("\"status\":\"ACTIVE\""));
        }
        try (var reader = reader(open(DELIVERY, "CLIENT", "owner", 300))) {
            assertTrue(nextData(reader).contains("\"status\":\"ACTIVE\""));
        }
    }

    @Test
    void aStreamEndsWithItsToken() throws Exception {
        try (var reader = reader(open(DELIVERY, "CLIENT", "owner", 2))) {
            assertNotNull(nextData(reader));
            assertNull(nextData(reader));
        }
    }
}
