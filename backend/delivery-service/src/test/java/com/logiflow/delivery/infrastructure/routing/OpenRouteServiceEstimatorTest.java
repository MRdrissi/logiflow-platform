package com.logiflow.delivery.infrastructure.routing;

import com.logiflow.delivery.domain.exception.routing.AddressNotResolvedException;
import com.logiflow.delivery.domain.exception.routing.DeliveryNotFeasibleException;
import com.logiflow.delivery.domain.exception.routing.RoutingServiceUnavailableException;
import com.logiflow.delivery.domain.model.valueobjects.location.Address;
import com.logiflow.delivery.domain.model.valueobjects.location.RouteEstimate;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.*;

// A local HTTP server plays the provider: no network access and no real key.
class OpenRouteServiceEstimatorTest {

    private static final Address RABAT = address("Avenue Mohammed V", "Rabat", "34.016", "-6.835");
    private static final Address SALE = address("Avenue Hassan II", "Salé", "34.038", "-6.807");
    private static final Address RABAT_TEXT = address("Avenue Mohammed V", "Rabat", null, null);
    private static final Address SALE_TEXT = address("Avenue Hassan II", "Salé", null, null);

    private static final String ROUTE =
            "{\"routes\":[{\"summary\":{\"distance\":6412.3,\"duration\":1401.2}}]}";

    private final List<String> requests = new CopyOnWriteArrayList<>();
    private final List<String> keys = new CopyOnWriteArrayList<>();

    private HttpServer server;
    private Reply directions = new Reply(200, ROUTE);

    @BeforeEach
    void startProvider() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/openrouteservice/v2/directions/driving-car",
                exchange -> reply(exchange, directions));
        server.start();
    }

    @AfterEach
    void stopProvider() {
        server.stop(0);
    }

    @Test
    void estimatesATripFromCoordinates() {
        RouteEstimate estimate = estimator("test-key").estimate(RABAT, SALE);

        assertEquals(new BigDecimal("6.4"), estimate.distanceKm());
        // 1401.2 s with the 1.5 traffic margin is 35.03 minutes.
        assertEquals(36, estimate.durationMinutes());
        assertEquals(RABAT, estimate.pickup());
        assertEquals(SALE, estimate.destination());

        assertEquals(1, requests.size());
        assertTrue(requests.get(0).contains("[[-6.835,34.016],[-6.807,34.038]]"),
                requests.get(0));
        assertFalse(requests.get(0).contains("Avenue"), requests.get(0));
        assertEquals(List.of("test-key"), keys);
    }

    @Test
    void requiresCoordinatesWithoutCallingTheProvider() {
        assertTrue(assertThrows(AddressNotResolvedException.class, () ->
                estimator("test-key").estimate(RABAT_TEXT, SALE))
                .getMessage().contains("pickup"));
        assertTrue(assertThrows(AddressNotResolvedException.class, () ->
                estimator("test-key").estimate(RABAT, SALE_TEXT))
                .getMessage().contains("destination"));
        assertTrue(requests.isEmpty());
    }

    @Test
    void namesThePointThatIsTooFarFromARoad() {
        directions = new Reply(404, error(2010,
                "Could not find routable point within a radius of 350.0 meters "
                        + "of specified coordinate 1: -6.807 34.038."));

        assertTrue(assertThrows(AddressNotResolvedException.class, () ->
                estimator("test-key").estimate(RABAT, SALE))
                .getMessage().contains("destination"));
    }

    @ParameterizedTest
    @ValueSource(ints = {2004, 2009, 2016})
    void reportsTripsWithoutARoad(int code) {
        directions = new Reply(404, error(code, "No route"));

        assertThrows(DeliveryNotFeasibleException.class, () ->
                estimator("test-key").estimate(RABAT, SALE));
    }

    @Test
    void rejectsATripToTheSamePlace() {
        assertThrows(DeliveryNotFeasibleException.class, () ->
                estimator("test-key").estimate(RABAT, RABAT));
        assertTrue(requests.isEmpty());
    }

    @ParameterizedTest
    @ValueSource(ints = {403, 429, 500, 503})
    void reportsProviderFailures(int status) {
        directions = new Reply(status, "{\"error\":\"refused\"}");

        assertThrows(RoutingServiceUnavailableException.class, () ->
                estimator("test-key").estimate(RABAT, SALE));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"routes\":[]}", "not json", ""})
    void reportsUnusableAnswers(String body) {
        directions = new Reply(200, body);

        assertThrows(RoutingServiceUnavailableException.class, () ->
                estimator("test-key").estimate(RABAT, SALE));
    }

    @Test
    void reportsATimeout() {
        CountDownLatch release = new CountDownLatch(1);
        directions = new Reply(200, ROUTE, release);

        try {
            assertThrows(RoutingServiceUnavailableException.class, () ->
                    estimator("test-key", Duration.ofSeconds(1)).estimate(RABAT, SALE));
        } finally {
            release.countDown();
        }
    }

    @Test
    void needsAKeyBeforeCallingTheProvider() {
        assertThrows(RoutingServiceUnavailableException.class, () ->
                estimator("").estimate(RABAT, SALE));
        assertTrue(requests.isEmpty());
    }

    // Long enough for a machine that builds every image at the same time.
    private OpenRouteServiceEstimator estimator(String key) {
        return estimator(key, Duration.ofSeconds(10));
    }

    private OpenRouteServiceEstimator estimator(String key, Duration timeout) {
        return new OpenRouteServiceEstimator(
                "http://127.0.0.1:" + server.getAddress().getPort(),
                key, timeout, timeout);
    }

    private void reply(HttpExchange exchange, Reply reply) throws IOException {
        try (exchange) {
            requests.add(new String(
                    exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            keys.add(exchange.getRequestHeaders().getFirst("Authorization"));

            if (reply.release() != null) {
                reply.release().await();
            }

            byte[] body = reply.body().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(reply.status(), body.length == 0 ? -1 : body.length);
            exchange.getResponseBody().write(body);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }

    private record Reply(int status, String body, CountDownLatch release) {
        Reply(int status, String body) {
            this(status, body, null);
        }
    }

    private static Address address(String street, String city, String latitude, String longitude) {
        return new Address(street, city, null, "MA",
                latitude == null ? null : new BigDecimal(latitude),
                longitude == null ? null : new BigDecimal(longitude));
    }

    private static String error(int code, String message) {
        return "{\"error\":{\"code\":" + code + ",\"message\":\"" + message + "\"}}";
    }
}
