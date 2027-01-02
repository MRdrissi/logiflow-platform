package com.logiflow.tracking.integration.live;

import com.logiflow.tracking.application.TourMaintenance;
import com.logiflow.tracking.application.TrackingQueries;
import com.logiflow.tracking.application.live.DelayAlerts;
import com.logiflow.tracking.application.live.LiveQueries;
import com.logiflow.tracking.application.live.LiveTracking;
import com.logiflow.tracking.domain.TrackingNotFoundException;
import com.logiflow.tracking.domain.model.Position;
import com.logiflow.tracking.domain.model.eta.Stop;
import com.logiflow.tracking.domain.model.eta.TourProgress.Signal;
import com.logiflow.tracking.domain.service.TravelForecast;
import com.logiflow.tracking.infrastructure.messaging.MessageEnvelope;
import com.logiflow.tracking.infrastructure.messaging.handler.DeliveryEventsHandler;
import com.logiflow.tracking.infrastructure.messaging.handler.DriverEventsHandler;
import com.logiflow.tracking.infrastructure.persistence.DeliveryTrackingStore;
import com.logiflow.tracking.infrastructure.persistence.TourStore;
import com.logiflow.tracking.infrastructure.persistence.route.DelayAlertStore;
import com.logiflow.tracking.infrastructure.persistence.route.RouteStore;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionOperations;

import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

import static java.util.UUID.randomUUID;
import static org.junit.jupiter.api.Assertions.*;

// From the events to the forecasts, on the real schema. Each test is rolled back, the
// published alerts included. Every leg takes ten minutes.
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = {
        "eureka.client.enabled=false", "logiflow.tracking.enabled=false"
})
@Transactional
class LiveTrackingIT {

    private static final Instant START = Instant.parse("2027-01-11T10:00:00Z");

    @Autowired private TourStore tours;
    @Autowired private DeliveryTrackingStore deliveries;
    @Autowired private RouteStore routes;
    @Autowired private DelayAlertStore alertStore;
    @Autowired private DelayAlerts alerts;
    @Autowired private TransactionOperations transactions;

    private final JsonMapper json = JsonMapper.builder().build();
    private final UUID driver = randomUUID();
    private final UUID route = randomUUID();
    private final UUID first = randomUUID();
    private final UUID second = randomUUID();
    private LiveQueries queries;

    @BeforeEach
    void theDriverLeavesForTheFirstPickup() {
        for (UUID delivery : List.of(first, second)) {
            delivery("DeliveryCreated", delivery, 1, Map.of("clientId", "client-" + delivery), 0);
        }
        driver("DriverAvailabilityChanged", "Driver", driver, 1,
                Map.of("accountId", driver.toString(), "availability", "BUSY"), 0);
        route(2, stop(first, "PICKUP", 0, 30, null), stop(second, "PICKUP", 0, 20, null),
                stop(first, "DROP_OFF", 30, 60, null), stop(second, "DROP_OFF", 30, 90, null));
        delivery("DeliveryPickupStarted", first, 3, Map.of("driverId", driver), 1);
        position(1);
    }

    private static Instant minute(int minutes) {
        return START.plus(Duration.ofMinutes(minutes));
    }

    private MessageEnvelope event(String type, String aggregate, UUID id, int version, Object body, int minute) {
        return MessageEnvelope.parse(json.writeValueAsString(new MessageEnvelope(randomUUID(), type, 1,
                new MessageEnvelope.Aggregate(aggregate, id, version), minute(minute), randomUUID(),
                json.valueToTree(body))));
    }

    private void delivery(String type, UUID delivery, int version, Object body, int minute) {
        new DeliveryEventsHandler(deliveries).handle(event(type, "Delivery", delivery, version, body, minute));
    }

    private void driver(String type, String aggregate, UUID id, int version, Object body, int minute) {
        new DriverEventsHandler(tours, routes).handle(event(type, aggregate, id, version, body, minute));
    }

    private static Map<String, Object> stop(UUID delivery, String type, int start, int end, Integer completed) {
        Map<String, Object> stop = new TreeMap<>(Map.of("deliveryId", delivery, "type", type,
                "latitude", 34.01, "longitude", -6.83, "startAt", minute(start), "endAt", minute(end)));
        stop.put("completedAt", completed == null ? null : minute(completed));
        return stop;
    }

    @SafeVarargs
    private void route(int version, Map<String, Object>... stops) {
        driver("RouteUpdated", "Route", route, version,
                Map.of("driverId", driver, "date", "2027-01-11", "stops", List.of(stops)), 0);
    }

    private void position(int minute) {
        UUID tour = tours.of(driver).get(0).id();
        tours.add(tour, new TreeMap<>(Map.of(minute(minute),
                new Position(minute(minute), new BigDecimal("34.0"), new BigDecimal("-6.8")))));
    }

    private LiveTracking refresh(int minute) {
        Clock clock = Clock.fixed(minute(minute), ZoneOffset.UTC);
        LiveTracking live = new LiveTracking(tours, routes, new TenMinutes(), alerts, clock);
        live.refresh();
        queries = new LiveQueries(new TrackingQueries(tours, deliveries, clock), tours, live, clock);
        return live;
    }

    private static final class TenMinutes implements TravelForecast {
        @Override
        public List<Duration> legs(Trip trip, Instant now) {
            return new ArrayList<>(java.util.Collections.nCopies(trip.stops().size(), Duration.ofMinutes(10)));
        }

        @Override
        public void forgetAllExcept(java.util.Set<UUID> tourIds) {
        }
    }

    @Test
    void theStopsOfTheTourAreForecastInOrder() {
        var stops = refresh(1).of(driver).orElseThrow().stops();
        assertEquals(List.of(minute(11), minute(26), minute(41), minute(56)),
                stops.stream().map(stop -> stop.estimatedArrivalAt()).toList());
        assertEquals(List.of(0, 6, 0, 0), stops.stream().map(stop -> stop.delayMinutes()).toList());
        assertEquals(1, alertStore.level(second, Stop.Type.PICKUP));
        assertEquals(stops, queries.ownTour(driver.toString()).stops());

        // An earlier route that arrives late changes nothing.
        route(1);
        assertEquals(4, refresh(1).of(driver).orElseThrow().stops().size());
    }

    @Test
    void aClientSeesOnlyTheNextStopOfTheirDelivery() {
        refresh(1);
        var view = queries.delivery(first, "client-" + first, false);
        assertEquals(Stop.Type.PICKUP, view.nextStop());
        assertEquals(minute(11), view.estimatedArrivalAt());
        assertEquals(Signal.LIVE, view.signal());
        // The driver has not left for this one yet.
        assertNull(queries.delivery(second, "client-" + second, false).estimatedArrivalAt());
        assertThrows(TrackingNotFoundException.class, () -> queries.delivery(first, "client-" + second, false));
    }

    @Test
    void aStopThatIsReachedOrDoneLeavesTheForecast() {
        delivery("DeliveryPickupReached", first, 4, Map.of("driverId", driver), 10);
        position(10);
        var stops = refresh(10).of(driver).orElseThrow().stops();
        assertEquals(minute(10), stops.get(0).reachedAt());
        assertEquals(minute(25), stops.get(1).estimatedArrivalAt());

        delivery("DeliveryCollected", first, 5, Map.of("driverId", driver), 12);
        route(3, stop(first, "PICKUP", 0, 30, 12), stop(second, "PICKUP", 0, 20, 12),
                stop(first, "DROP_OFF", 30, 60, null));
        new TourMaintenance(tours, routes, alertStore, transactions, Clock.fixed(minute(12), ZoneOffset.UTC)).run();
        assertEquals(1, refresh(12).of(driver).orElseThrow().stops().size());
        assertEquals(0, alertStore.level(second, Stop.Type.PICKUP));
    }

    @Test
    void noArrivalIsAnnouncedDuringABreakdown() {
        driver("DriverAvailabilityChanged", "Driver", driver, 2,
                Map.of("accountId", driver.toString(), "availability", "OFFLINE"), 2);
        delivery("DeliveryInterrupted", first, 6, Map.of("driverId", driver), 2);
        assertTrue(refresh(2).of(driver).orElseThrow().stops().stream()
                .allMatch(stop -> stop.estimatedArrivalAt() == null));
        var view = queries.delivery(first, "client-" + first, false);
        assertNotNull(view.position());
        assertNull(view.estimatedArrivalAt());
    }
}
