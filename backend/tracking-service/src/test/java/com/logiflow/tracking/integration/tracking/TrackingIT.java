package com.logiflow.tracking.integration.tracking;

import com.logiflow.tracking.application.PositionRecorder;
import com.logiflow.tracking.application.TourMaintenance;
import com.logiflow.tracking.application.TrackingQueries;
import com.logiflow.tracking.domain.TrackingNotFoundException;
import com.logiflow.tracking.domain.model.DeliveryTracking;
import com.logiflow.tracking.domain.model.DeliveryTracking.Status;
import com.logiflow.tracking.domain.model.Position;
import com.logiflow.tracking.infrastructure.messaging.MessageEnvelope;
import com.logiflow.tracking.infrastructure.messaging.TrackingEventPublisher;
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
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static java.util.UUID.randomUUID;
import static org.junit.jupiter.api.Assertions.*;

// The events are handled one by one and each test is rolled back: the queues stay untouched,
// except for the publication, whose message is rolled back too.
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = {
        "eureka.client.enabled=false", "logiflow.tracking.enabled=false"
})
@Transactional
class TrackingIT {

    private static final Instant START = Instant.parse("2027-01-11T09:00:00Z");

    @Autowired private TourStore tours;
    @Autowired private DeliveryTrackingStore deliveries;
    @Autowired private RouteStore routes;
    @Autowired private DelayAlertStore alerts;
    @Autowired private TrackingEventPublisher publisher;
    @Autowired private TransactionOperations transactions;

    private final JsonMapper json = JsonMapper.builder().build();
    private final UUID omar = randomUUID();
    private final UUID sara = randomUUID();
    private final UUID delivery = randomUUID();
    private final String client = randomUUID().toString();
    private int driverVersion;

    @BeforeEach
    void startTheTour() {
        delivery("DeliveryCreated", 1, null, START.minusSeconds(3600));
        delivery("DeliveryAssigned", 2, omar, START.minusSeconds(3600));
        availability(omar, "AVAILABLE", START.minusSeconds(3600));
        availability(omar, "BUSY", START);
        assertEquals(new DeliveryTracking(delivery, Status.WAITING, null), followed());
        delivery("DeliveryPickupStarted", 3, omar, START.plusSeconds(1));
    }

    private static Instant minute(int minutes) {
        return START.plus(Duration.ofMinutes(minutes));
    }

    private MessageEnvelope event(String type, String aggregate, UUID id, int version, Object body, Instant at) {
        // The same path as a real message.
        return MessageEnvelope.parse(json.writeValueAsString(new MessageEnvelope(randomUUID(), type, 1,
                new MessageEnvelope.Aggregate(aggregate, id, version), at, randomUUID(), json.valueToTree(body))));
    }

    private void availability(UUID driver, String availability, Instant at) {
        new DriverEventsHandler(tours, routes).handle(event("DriverAvailabilityChanged", "Driver", driver,
                ++driverVersion, Map.of("accountId", driver.toString(), "availability", availability), at));
    }

    private void delivery(String type, int version, UUID driver, Instant at) {
        Object body = driver == null ? Map.of("clientId", client) : Map.of("driverId", driver);
        new DeliveryEventsHandler(deliveries).handle(event(type, "Delivery", delivery, version, body, at));
    }

    private static Position place(String latitude, Instant at) {
        return new Position(at, new BigDecimal(latitude), new BigDecimal("-6.835"));
    }

    private int send(UUID driver, Position... positions) {
        Clock clock = Clock.fixed(minute(120), ZoneOffset.UTC);
        return new PositionRecorder(tours, publisher, transactions, clock)
                .record(driver.toString(), List.of(positions)).accepted();
    }

    private TrackingQueries queries(Instant now) {
        return new TrackingQueries(tours, deliveries, Clock.fixed(now, ZoneOffset.UTC));
    }

    private DeliveryTracking followed() {
        return queries(minute(0)).delivery(delivery, client, false);
    }

    private void maintain(Instant now) {
        new TourMaintenance(tours, routes, alerts, transactions, Clock.fixed(now, ZoneOffset.UTC)).run();
    }

    @Test
    void latePositionsKeepTheirMeasurementTime() {
        Position first = place("34.01", minute(1));
        Position second = place("34.02", minute(2));
        assertEquals(1, send(omar, second));
        assertEquals(1, send(omar, second, first));

        // The tour is in measurement order and the client sees the last position only.
        assertEquals(List.of(first, second), queries(minute(3)).tour(omar).positions());
        assertEquals(new DeliveryTracking(delivery, Status.ACTIVE, second), followed());
        assertEquals(0, send(sara, first));
    }

    @Test
    void aDeliveryIsVisibleToItsClientAndToTheAdministrator() {
        assertThrows(TrackingNotFoundException.class,
                () -> queries(START).delivery(delivery, "another-client", false));
        assertEquals(Status.ACTIVE, queries(START).delivery(delivery, "admin", true).status());
        assertThrows(TrackingNotFoundException.class, () -> queries(START).tour(sara));
    }

    @Test
    void aBreakdownFreezesThePositionUntilTheTransfer() {
        Position breakdown = place("34.02", minute(10));
        send(omar, breakdown);
        availability(omar, "OFFLINE", minute(10));
        delivery("DeliveryInterrupted", 6, omar, minute(11));
        assertEquals(0, send(omar, place("34.03", minute(12))));
        assertEquals(new DeliveryTracking(delivery, Status.INTERRUPTED, breakdown), followed());

        // The tour lasts as long as the parcel waits, even for days.
        maintain(minute(11).plus(Duration.ofDays(3)));
        assertNull(queries(minute(12)).tour(omar).endedAt());

        availability(sara, "BUSY", minute(20));
        send(sara, place("34.05", minute(25)));
        delivery("DeliveryResumed", 7, sara, minute(30));
        assertEquals(new DeliveryTracking(delivery, Status.ACTIVE, null), followed());
        Position resumed = place("34.06", minute(31));
        send(sara, resumed);
        assertEquals(resumed, followed().position());

        maintain(minute(32));
        assertEquals(minute(32), queries(minute(33)).tour(omar).endedAt());
    }

    @Test
    void nothingIsTrackedAfterTheEnd() {
        send(omar, place("34.01", minute(1)));
        delivery("DeliveryCompleted", 9, omar, minute(30));
        availability(omar, "AVAILABLE", minute(30));
        assertEquals(new DeliveryTracking(delivery, Status.ENDED, null), followed());

        // An earlier event that arrives late does not open the tracking again.
        delivery("DeliveryDropOffStarted", 6, omar, minute(20));
        assertEquals(Status.ENDED, followed().status());
        assertEquals(0, send(omar, place("34.01", minute(31))));
        assertEquals(1, send(omar, place("34.01", minute(29))));
    }

    @Test
    void theToursAreDeletedTwentyFourHoursAfterTheirEnd() {
        send(omar, place("34.01", minute(1)));
        availability(omar, "AVAILABLE", minute(30));
        maintain(minute(30).plus(Duration.ofHours(24)));
        assertEquals(1, tours.of(omar).size());
        maintain(minute(30).plus(Duration.ofHours(24)).plusSeconds(1));
        assertEquals(List.of(), tours.of(omar));
    }
}
