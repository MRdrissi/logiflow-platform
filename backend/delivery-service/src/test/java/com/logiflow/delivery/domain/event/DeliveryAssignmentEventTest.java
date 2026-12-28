package com.logiflow.delivery.domain.event;

import com.logiflow.delivery.domain.event.metadata.EventMetadata;
import com.logiflow.delivery.domain.model.valueobjects.DeliveryAssignment;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class DeliveryAssignmentEventTest {

    private final UUID deliveryId = UUID.randomUUID();
    private final DeliveryAssignment first = new DeliveryAssignment(UUID.randomUUID(), UUID.randomUUID());
    private final DeliveryAssignment second = new DeliveryAssignment(UUID.randomUUID(), UUID.randomUUID());

    private EventMetadata metadata(int version) {
        return new EventMetadata(
                UUID.randomUUID(), deliveryId, version, EventMetadata.SCHEMA_VERSION,
                Instant.parse("2027-01-10T10:00:00Z"), "assignment-service", UUID.randomUUID()
        );
    }

    @Test
    void assignmentKeepsItsIdentityAndMetadata() {
        EventMetadata metadata = metadata(2);
        DeliveryAssigned event = new DeliveryAssigned(metadata, first);

        assertEquals("DeliveryAssigned", event.eventType());
        assertEquals(metadata, event.metadata());
        assertEquals(first.driverId(), event.assignment().driverId());
        assertEquals(first.routeId(), event.assignment().routeId());
    }

    @Test
    void reassignmentPreservesBothAssignmentsAndTheStoredSchema() {
        DeliveryReassigned event = new DeliveryReassigned(metadata(3), first, second);

        assertEquals("DeliveryReassigned", event.eventType());
        assertEquals(first, event.previousAssignment());
        assertEquals(second, event.assignment());
        assertEquals(3, event.metadata().aggregateVersion());
        assertEquals(2, event.metadata().eventSchemaVersion());
    }

    @Test
    void bothInternalIdentifiersAreRequired() {
        assertThrows(NullPointerException.class, () -> new DeliveryAssignment(null, first.routeId()));
        assertThrows(NullPointerException.class, () -> new DeliveryAssignment(first.driverId(), null));
    }

    @Test
    void assignmentRejectsIncompleteEvents() {
        assertThrows(NullPointerException.class, () -> new DeliveryAssigned(null, first));
        assertThrows(NullPointerException.class, () -> new DeliveryAssigned(metadata(2), null));
    }

    @Test
    void reassignmentRejectsIncompleteEvents() {
        assertThrows(NullPointerException.class, () -> new DeliveryReassigned(null, first, second));
        assertThrows(NullPointerException.class, () -> new DeliveryReassigned(metadata(3), null, second));
        assertThrows(NullPointerException.class, () -> new DeliveryReassigned(metadata(3), first, null));
    }

    @Test
    void rejectsImpossiblePositionsInTheDeliveryHistory() {
        assertThrows(IllegalArgumentException.class, () -> new DeliveryAssigned(metadata(1), first));
        assertThrows(IllegalArgumentException.class, () -> new DeliveryReassigned(metadata(2), first, second));
    }

    @Test
    void identicalDriverAndRouteCannotProduceAReassignment() {
        DeliveryAssignment same = new DeliveryAssignment(first.driverId(), first.routeId());
        assertThrows(IllegalArgumentException.class, () -> new DeliveryReassigned(metadata(3), first, same));
    }
}
