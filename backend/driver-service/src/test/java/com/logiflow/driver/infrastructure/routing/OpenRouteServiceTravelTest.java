package com.logiflow.driver.infrastructure.routing;

import com.logiflow.driver.domain.service.planning.TravelEstimator.Leg;
import com.logiflow.driver.domain.service.planning.TravelEstimator.Position;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

// A local HTTP server plays the provider: no network access and no real key.
class OpenRouteServiceTravelTest {

    private static final Position RABAT = position("34.016", "-6.835");
    private static final Position SALE = position("34.038", "-6.807");
    private static final String MATRIX = """
            {"distances":[[0,6412.3],[7000,0]],"durations":[[0,1401.2],[1500,0]]}
            """;

    private final List<String> requests = new CopyOnWriteArrayList<>();
    private final List<String> keys = new CopyOnWriteArrayList<>();
    private HttpServer server;
    private int status = 200;
    private String body = MATRIX;

    private static Position position(String latitude, String longitude) {
        return new Position(new BigDecimal(latitude), new BigDecimal(longitude));
    }

    @BeforeEach
    void startProvider() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/openrouteservice/v2/matrix/driving-car", exchange -> {
            requests.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            keys.add(exchange.getRequestHeaders().getFirst("Authorization"));
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stopProvider() {
        server.stop(0);
    }

    private OpenRouteServiceTravel travel(String key) {
        return new OpenRouteServiceTravel("http://127.0.0.1:" + server.getAddress().getPort(),
                key, Duration.ofSeconds(2), Duration.ofSeconds(2));
    }

    @Test
    void readsBothDirectionsWithOneRequest() {
        // The same place with other decimals is not sent twice.
        var legs = travel("test-key").estimate(List.of(RABAT, SALE, position("34.0160", "-6.8350")));

        // The durations carry the 1.5 traffic margin.
        assertEquals(new Leg(6.4123, 2102), legs.between(RABAT, SALE));
        assertEquals(new Leg(7, 2250), legs.between(SALE, RABAT));
        assertEquals(new Leg(0, 0), legs.between(RABAT, RABAT));
        assertEquals(1, requests.size());
        assertTrue(requests.get(0).contains("[[-6.835,34.016],[-6.807,34.038]]"), requests.get(0));
        assertEquals(List.of("test-key"), keys);
    }

    @Test
    void aMissingLegAloneIsApproximated() {
        body = "{\"distances\":[[0,null],[7000,0]],\"durations\":[[0,null],[1500,0]]}";
        var legs = travel("test-key").estimate(List.of(RABAT, SALE));
        assertEquals(RABAT.approximateLegTo(SALE), legs.between(RABAT, SALE));
        assertEquals(new Leg(7, 2250), legs.between(SALE, RABAT));
    }

    @Test
    void aNewAttemptAsksTheProviderOnlyForUnknownRoads() {
        var travel = travel("test-key");
        travel.estimate(List.of(RABAT, SALE));
        assertEquals(new Leg(7, 2250), travel.estimate(List.of(SALE, RABAT)).between(SALE, RABAT));
        assertEquals(1, requests.size());
    }

    @Test
    void aFailureIsNotRemembered() {
        var travel = travel("test-key");
        status = 500;
        travel.estimate(List.of(RABAT, SALE));
        status = 200;
        assertEquals(new Leg(7, 2250), travel.estimate(List.of(RABAT, SALE)).between(SALE, RABAT));
        assertEquals(2, requests.size());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "403|{}", "429|{}", "500|{}", "200|{}", "200|not json", "200|''"})
    void providerFailuresFallBackToAnApproximation(int answer, String content) {
        status = answer;
        body = content;
        var legs = travel("test-key").estimate(List.of(RABAT, SALE));
        assertEquals(RABAT.approximateLegTo(SALE), legs.between(RABAT, SALE));
        assertEquals(1, requests.size());
    }

    @Test
    void doesNotCallTheProviderWithoutAKeyOrWithTooManyPositions() {
        assertTrue(travel("").estimate(List.of(RABAT, SALE)).between(RABAT, SALE).kilometers() > 3);
        travel("test-key").estimate(List.of(RABAT));
        travel("test-key").estimate(IntStream.range(0, 51)
                .mapToObj(i -> position("34", "-6." + (100 + i))).toList());
        assertTrue(requests.isEmpty());
    }
}
