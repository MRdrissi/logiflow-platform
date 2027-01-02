package com.logiflow.notification.integration.persistence;

import com.logiflow.notification.application.NotificationCleanup;
import com.logiflow.notification.application.NotificationEvents;
import com.logiflow.notification.application.NotificationSending;
import com.logiflow.notification.domain.model.Channel;
import com.logiflow.notification.domain.model.NotificationStatus;
import com.logiflow.notification.domain.model.NotificationType;
import com.logiflow.notification.domain.model.SendingHistory;
import com.logiflow.notification.domain.repository.HistoryFilter;
import com.logiflow.notification.domain.service.ChannelSender;
import com.logiflow.notification.infrastructure.messaging.MessageEnvelope;
import com.logiflow.notification.infrastructure.persistence.DriverAccountStore;
import com.logiflow.notification.infrastructure.persistence.NotificationStore;
import com.logiflow.notification.infrastructure.persistence.SendingHistoryStore;
import com.logiflow.notification.infrastructure.persistence.TrackedDeliveryStore;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.logiflow.notification.domain.model.NotificationType.*;
import static org.junit.jupiter.api.Assertions.*;

// From the message to the sending, with Oracle. Each test is rolled back.
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = {
        "eureka.client.enabled=false", "logiflow.notifications.enabled=false"
})
@Transactional
class NotificationFlowIT {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    // Far in the past, so that no other pending notification is due.
    private static final Instant NOW = Instant.parse("2020-01-11T10:20:00Z");

    @Autowired private NotificationEvents events;
    @Autowired private NotificationStore notifications;
    @Autowired private TrackedDeliveryStore deliveries;
    @Autowired private DriverAccountStore accounts;
    @Autowired private SendingHistoryStore history;
    @Autowired private JdbcTemplate jdbc;

    private final UUID delivery = UUID.randomUUID();
    private final UUID omar = UUID.randomUUID();
    private final UUID sara = UUID.randomUUID();

    private MessageEnvelope message(String type, String aggregate, UUID id, int version, Object payload) {
        return new MessageEnvelope(UUID.randomUUID(), type, 1, new MessageEnvelope.Aggregate(aggregate, id, version),
                NOW, UUID.randomUUID(), JSON.valueToTree(payload));
    }

    private MessageEnvelope created() {
        return message("DeliveryCreated", "Delivery", delivery, 1, Map.of("reference", "LF-1", "clientId", "client",
                "destination", Map.of("address", Map.of("street", "Avenue Hassan II"),
                        "timeWindow", Map.of("endAt", "2027-01-11T10:30:00Z"))));
    }

    private MessageEnvelope event(String type, int version) {
        return message(type, "Delivery", delivery, version, Map.of("driverId", omar, "routeId", UUID.randomUUID()));
    }

    private MessageEnvelope planned() {
        return message("DeliveryTransferPlanned", "Delivery", delivery, 6,
                Map.of("driverId", sara, "routeId", UUID.randomUUID()));
    }

    private List<SendingHistory> history() {
        return history.search(new HistoryFilter(0, 100, null, delivery));
    }

    private List<NotificationType> types() {
        return history().stream().map(SendingHistory::type).sorted().toList();
    }

    private NotificationSending sendingAt(Instant at) {
        return new NotificationSending(notifications, accounts, Clock.fixed(at, ZoneOffset.UTC));
    }

    private static ChannelSender sender(List<String> sent, boolean failing) {
        return new ChannelSender() {
            @Override
            public Channel channel() {
                return Channel.PUSH;
            }

            @Override
            public void send(String accountId, String title, String body) {
                if (failing) throw new IllegalStateException(body);
                sent.add(accountId + ": " + title);
            }
        };
    }

    // The creation date comes from the clock of the application.
    private void makeDue() {
        jdbc.update("UPDATE NOTIFICATIONS SET NEXT_ATTEMPT_AT = ? WHERE DELIVERY_ID = ? AND STATUS = 'PENDING'",
                NOW.atOffset(ZoneOffset.UTC), delivery.toString());
    }

    @Test
    void aReplayedEventCreatesNothingMore() {
        var all = List.of(created(), event("DeliveryAssigned", 2), event("DeliveryPickupStarted", 3));
        all.forEach(events::deliveryEvent);
        var expected = List.of(DRIVER_FOUND, PICKUP_STARTED, NEW_MISSION);
        assertEquals(expected, types());

        all.forEach(events::deliveryEvent);
        // Even if the state of the delivery is lost, the facts are already notified.
        jdbc.update("DELETE FROM TRACKED_DELIVERIES WHERE DELIVERY_ID = ?", delivery.toString());
        List.of(created(), event("DeliveryAssigned", 2), event("DeliveryPickupStarted", 3))
                .forEach(events::deliveryEvent);
        assertEquals(expected, types());
    }

    @Test
    void theReceptionOrderDoesNotMatter() {
        events.driverEvent(planned());
        events.deliveryEvent(event("DeliveryCompleted", 4));
        events.deliveryEvent(event("DeliveryCollected", 3));
        events.deliveryEvent(event("DeliveryCollected", 3));
        events.deliveryEvent(event("DeliveryAssigned", 2));
        assertEquals(List.of(), types());

        events.deliveryEvent(created());
        assertEquals(List.of(DRIVER_FOUND, PARCEL_COLLECTED, DELIVERED, NEW_MISSION, ROUTE_UPDATED), types());
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM PARKED_MESSAGES WHERE DELIVERY_ID = ?",
                Integer.class, delivery.toString()));
    }

    @Test
    void anIncidentIsSavedForTheAdministratorsWithoutPersonalData() {
        var body = Map.of("reference", "INC-TEST", "reason", "VEHICLE_BREAKDOWN",
                "deliveries", List.of(Map.of("deliveryId", delivery, "parcelOnBoard", true)));
        UUID incident = UUID.randomUUID();
        events.driverEvent(message("IncidentReported", "Incident", incident, 1, body));
        events.driverEvent(message("IncidentReported", "Incident", incident, 1, body));

        assertEquals(1, history().size());
        var saved = history().get(0);
        assertEquals("INC-TEST was reported: vehicle breakdown.", saved.body());
        assertEquals(NotificationStatus.SENT, saved.status());

        events.deliveryEvent(created());
        events.deliveryEvent(event("DeliveryAssigned", 2));
        assertEquals(0, jdbc.queryForObject("""
                SELECT COUNT(*) FROM NOTIFICATIONS WHERE DELIVERY_ID = ? AND (BODY LIKE '%Avenue%' OR TITLE LIKE '%Avenue%')
                """, Integer.class, delivery.toString()));
    }

    @Test
    void theLatestAccountOfTheDriverReceivesTheNotification() {
        events.driverEvent(message("DriverUpdated", "Driver", omar, 2, Map.of("accountId", "new")));
        events.driverEvent(message("DriverCreated", "Driver", omar, 1, Map.of("accountId", "old")));
        events.deliveryEvent(created());
        events.deliveryEvent(event("DeliveryAssigned", 2));
        makeDue();

        List<String> sent = new ArrayList<>();
        sendingAt(NOW).sendDue(sender(sent, false));
        sendingAt(NOW.plusSeconds(600)).sendDue(sender(sent, false));

        assertEquals(List.of("client: Driver found", "new: New mission"), sent.stream().sorted().toList());
        assertTrue(history().stream().allMatch(h -> h.status() == NotificationStatus.SENT
                && h.attempts().size() == 1 && h.attempts().get(0).errorCode() == null));
    }

    @Test
    void aFailingProviderIsTriedFiveTimesWithoutBlockingTheAdministrators() {
        events.deliveryEvent(created());
        events.deliveryEvent(event("DeliveryFailed", 2));
        makeDue();
        assertEquals(NotificationStatus.SENT, find(DELIVERY_CLOSED_AS_FAILED).status());

        var failing = sender(List.of(), true);
        for (int minute = 0; minute <= 40; minute++) {
            sendingAt(NOW.plus(Duration.ofMinutes(minute))).sendDue(failing);
        }

        var failed = find(DELIVERY_FAILED);
        assertEquals(NotificationStatus.FAILED, failed.status());
        assertEquals(List.of(0L, 1L, 5L, 15L, 30L), failed.attempts().stream()
                .map(attempt -> Duration.between(NOW, attempt.attemptedAt()).toMinutes()).toList());
        assertEquals("IllegalStateException", failed.attempts().get(4).errorCode());
        assertEquals(1, jdbc.queryForObject("""
                SELECT COUNT(*) FROM NOTIFICATIONS WHERE DEDUPLICATION_KEY = 'SENDING_FAILED:PUSH:2020-01-11T10:00:00Z'
                """, Integer.class));
    }

    private SendingHistory find(NotificationType type) {
        return history().stream().filter(h -> h.type() == type).findFirst().orElseThrow();
    }

    @Test
    void oldDataIsDeletedAfterNinetyDays() {
        events.deliveryEvent(created());
        events.deliveryEvent(event("DeliveryFailed", 2));
        UUID unknown = UUID.randomUUID();
        events.deliveryEvent(message("DeliveryCompleted", "Delivery", unknown, 9, Map.of("driverId", omar)));
        // The promised time of the delivery is in 2027 too.
        Instant last = Instant.now().isAfter(Instant.parse("2027-01-11T10:30:00Z"))
                ? Instant.now() : Instant.parse("2027-01-11T10:30:00Z");

        cleanupAt(Instant.now().plus(Duration.ofDays(8)));
        assertEquals(2, history().size());
        assertEquals(1, tracked(delivery));
        assertEquals(0, tracked(unknown));

        cleanupAt(last.plus(Duration.ofDays(91)));
        assertEquals(0, history().size());
        assertEquals(0, tracked(delivery));
    }

    private void cleanupAt(Instant at) {
        new NotificationCleanup(notifications, deliveries, Clock.fixed(at, ZoneOffset.UTC)).deleteOld();
    }

    private int tracked(UUID id) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM TRACKED_DELIVERIES WHERE DELIVERY_ID = ?",
                Integer.class, id.toString());
    }
}
