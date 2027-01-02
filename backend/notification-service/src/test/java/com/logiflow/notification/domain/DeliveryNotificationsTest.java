package com.logiflow.notification.domain;

import com.logiflow.notification.domain.model.DeliveryEvent;
import com.logiflow.notification.domain.model.Notification;
import com.logiflow.notification.domain.model.NotificationType;
import com.logiflow.notification.domain.model.TrackedDelivery;
import com.logiflow.notification.domain.service.DeliveryNotifications;
import com.logiflow.notification.domain.service.RetryPolicy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.IntStream;

import static com.logiflow.notification.domain.model.NotificationType.*;
import static org.junit.jupiter.api.Assertions.*;

// The catalog of the contract, event by event.
class DeliveryNotificationsTest {

    private static final UUID DELIVERY = UUID.randomUUID();
    private static final UUID OMAR = UUID.randomUUID();
    private static final UUID SARA = UUID.randomUUID();
    private static final Instant PROMISED = Instant.parse("2027-01-11T10:30:00Z");

    private static TrackedDelivery delivery(boolean interrupted, boolean returning) {
        return new TrackedDelivery(DELIVERY, 6, "LF-1", "client", PROMISED, OMAR, interrupted, returning);
    }

    private static DeliveryEvent event(String type, UUID driver, UUID previous, String operation, Instant arrival) {
        return new DeliveryEvent(DELIVERY, 7, type, null, null, null, driver, previous, operation, arrival);
    }

    private static DeliveryEvent event(String type) {
        return event(type, OMAR, null, null, null);
    }

    private static List<NotificationType> types(List<Notification> notifications) {
        return notifications.stream().map(Notification::type).toList();
    }

    @ParameterizedTest
    @CsvSource({
            "DeliveryAssigned, DRIVER_FOUND NEW_MISSION",
            "DeliveryPickupStarted, PICKUP_STARTED",
            "DeliveryCollected, PARCEL_COLLECTED",
            "DeliveryInterrupted, DELIVERY_INTERRUPTED",
            "DeliveryReturnRequired, RETURN_TO_SENDER RETURN_PLANNED",
            "DeliveryCompleted, DELIVERED",
            "DeliveryFailed, DELIVERY_FAILED DELIVERY_CLOSED_AS_FAILED",
            "DeliveryCancelled, MISSION_REMOVED"
    })
    void eachEventNotifiesItsRecipients(String type, String expected) {
        assertEquals(Arrays.stream(expected.split(" ")).map(NotificationType::valueOf).toList(),
                types(DeliveryNotifications.of(delivery(false, false), event(type))));
    }

    @ParameterizedTest
    @ValueSource(strings = {"DeliveryCreated", "DeliveryPickupReached", "DeliveryDropOffStarted",
            "DeliveryDropOffReached", "DeliveryRecipientVerified", "DeliveryReturnStarted",
            "DeliveryReturnReached", "DeliveryReturned"})
    void theSmallStepsNotifyNobody(String type) {
        assertEquals(List.of(), DeliveryNotifications.of(delivery(false, false), event(type)));
    }

    @Test
    void aReassignmentTellsBothDriversAndTheClientOnlyAfterAnInterruption() {
        var event = event("DeliveryReassigned", SARA, OMAR, null, null);

        var before = DeliveryNotifications.of(delivery(false, false), event);
        assertEquals(List.of(NEW_MISSION, MISSION_REMOVED), types(before));
        assertEquals(List.of(SARA.toString(), OMAR.toString()),
                before.stream().map(Notification::recipientId).toList());

        assertEquals(List.of(DELIVERY_RESUMED, NEW_MISSION, MISSION_REMOVED),
                types(DeliveryNotifications.of(delivery(true, false), event)));
    }

    // INC-014 of the SFD announces 8 minutes to the client.
    @ParameterizedTest
    @CsvSource({
            "-10, DELIVERY_RESUMED", "4, DELIVERY_RESUMED", "5, DELAY_EXPECTED", "8, DELAY_EXPECTED",
            "14, DELAY_EXPECTED", "15, DELAY_EXPECTED MAJOR_DELAY"
    })
    void theDelayDecidesWhoIsTold(int minutes, String expected) {
        var event = event("DeliveryResumed", SARA, OMAR, null, PROMISED.plus(Duration.ofMinutes(minutes)));
        var notifications = DeliveryNotifications.of(delivery(true, false), event);

        assertEquals(Arrays.stream(expected.split(" ")).map(NotificationType::valueOf).toList(),
                types(notifications));
        if (minutes == 8) {
            assertEquals("Delivery LF-1 has resumed. It should arrive about 8 minutes late.",
                    notifications.get(0).body());
        }
        // A parcel going back has no promised time.
        assertEquals(List.of(DELIVERY_RESUMED),
                types(DeliveryNotifications.of(delivery(true, true), event)));
    }

    @Test
    void onlyAFailedDropOffIsAnnounced() {
        assertEquals(List.of(DROP_OFF_FAILED), types(DeliveryNotifications.of(delivery(false, false),
                event("DeliveryAttemptFailed", OMAR, null, "DROP_OFF", null))));
        for (String operation : List.of("PICKUP", "RETURN")) {
            assertEquals(List.of(), DeliveryNotifications.of(delivery(false, false),
                    event("DeliveryAttemptFailed", OMAR, null, operation, null)));
        }
    }

    @Test
    void anUnknownClientOrAMissingDriverIsNotNotified() {
        var anonymous = new TrackedDelivery(DELIVERY, 1, "LF-1", null, PROMISED, null, false, false);
        assertEquals(List.of(NEW_MISSION), types(DeliveryNotifications.of(anonymous, event("DeliveryAssigned"))));
        assertEquals(List.of(), DeliveryNotifications.of(anonymous, event("DeliveryCancelled", null, null, null, null)));
    }

    @Test
    void theSameFactAlwaysHasTheSameKey() {
        var first = DeliveryNotifications.of(delivery(false, false), event("DeliveryAssigned"));
        assertEquals(first, DeliveryNotifications.of(delivery(false, false), event("DeliveryAssigned")));
        assertEquals(2, first.stream().map(Notification::deduplicationKey).distinct().count());
    }

    @Test
    void theStateFollowsTheEvents() {
        var created = TrackedDelivery.unknown(DELIVERY).after(new DeliveryEvent(DELIVERY, 1, "DeliveryCreated",
                "LF-1", "client", PROMISED, null, null, null, null));
        assertEquals(new TrackedDelivery(DELIVERY, 1, "LF-1", "client", PROMISED, null, false, false), created);

        var interrupted = created.after(event("DeliveryAssigned")).after(event("DeliveryInterrupted"));
        assertTrue(interrupted.interrupted());
        assertEquals(OMAR, interrupted.driverId());

        var resumed = interrupted.after(event("DeliveryReturnRequired"))
                .after(event("DeliveryResumed", SARA, OMAR, null, PROMISED));
        assertFalse(resumed.interrupted());
        assertTrue(resumed.returning());
        assertEquals(SARA, resumed.driverId());
        assertEquals("LF-1", resumed.reference());
    }

    @Test
    void fiveAttemptsTakeThirtyMinutesWithGrowingDelays() {
        var delays = IntStream.rangeClosed(1, 4).mapToObj(n -> RetryPolicy.delayAfter(n).orElseThrow()).toList();
        assertEquals(delays.stream().sorted().distinct().toList(), delays);
        assertEquals(Duration.ofMinutes(30), delays.stream().reduce(Duration.ZERO, Duration::plus));
        assertEquals(Optional.empty(), RetryPolicy.delayAfter(5));
        assertEquals(Optional.empty(), RetryPolicy.delayAfter(6));
    }
}
