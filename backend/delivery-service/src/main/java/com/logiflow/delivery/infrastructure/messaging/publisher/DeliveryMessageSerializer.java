package com.logiflow.delivery.infrastructure.messaging.publisher;

import com.logiflow.delivery.domain.event.DeliveryAssigned;
import com.logiflow.delivery.domain.event.DeliveryAttemptFailed;
import com.logiflow.delivery.domain.event.DeliveryCancelled;
import com.logiflow.delivery.domain.event.DeliveryCreated;
import com.logiflow.delivery.domain.event.DeliveryEvent;
import com.logiflow.delivery.domain.event.DeliveryExecutionEvent;
import com.logiflow.delivery.domain.event.DeliveryReassigned;
import com.logiflow.delivery.domain.event.DeliveryResumed;
import com.logiflow.delivery.domain.event.metadata.EventMetadata;
import com.logiflow.delivery.domain.model.enums.CancellationReason;
import com.logiflow.delivery.domain.model.valueobjects.Parcel;
import com.logiflow.delivery.domain.model.valueobjects.location.Address;
import com.logiflow.delivery.domain.model.valueobjects.location.DeliveryPoint;
import com.logiflow.delivery.domain.model.valueobjects.location.DeliveryPoint.TimeWindow;
import com.logiflow.delivery.infrastructure.messaging.MessageEnvelope;

import org.springframework.stereotype.Component;

import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.UUID;

// Published format, independent of the Event Store format (messaging contract v1).
@Component
class DeliveryMessageSerializer {

    private static final int SCHEMA_VERSION = 1;
    private static final String AGGREGATE_TYPE = "Delivery";

    private final JsonMapper jsonMapper =
            JsonMapper.builder().build();

    String serialize(DeliveryEvent event) {

        EventMetadata metadata = event.metadata();

        return jsonMapper.writeValueAsString(new MessageEnvelope(
                metadata.eventId(),
                event.eventType(),
                SCHEMA_VERSION,
                new MessageEnvelope.Aggregate(
                        AGGREGATE_TYPE,
                        metadata.deliveryId(),
                        metadata.aggregateVersion()
                ),
                metadata.occurredAt(),
                metadata.commandId(),
                jsonMapper.valueToTree(payload(event))
        ));
    }

    // Contacts, instructions, comment, quote and price are never published. The account of the
    // client is, so that the tracking service recognizes the owner of the delivery.
    private Object payload(DeliveryEvent event) {

        if (event instanceof DeliveryCreated created) {
            return new CreatedPayload(
                    created.reference(),
                    created.clientId(),
                    Stop.of(created.pickup()),
                    Stop.of(created.destination()),
                    created.parcel()
            );
        }

        if (event instanceof DeliveryAssigned assigned) {
            var current = assigned.assignment();
            return new AssignedPayload(current.driverId(), current.routeId());
        }

        if (event instanceof DeliveryReassigned reassigned) {
            var previous = reassigned.previousAssignment();
            var current = reassigned.assignment();
            return new ReassignedPayload(previous.driverId(), previous.routeId(),
                    current.driverId(), current.routeId());
        }

        if (event instanceof DeliveryResumed resumed) {
            var previous = resumed.previousAssignment();
            var current = resumed.assignment();
            return new ResumedPayload(previous.driverId(), previous.routeId(),
                    current.driverId(), current.routeId(), resumed.estimatedArrivalAt());
        }

        if (event instanceof DeliveryAttemptFailed failed) {
            var current = failed.assignment();
            return new AttemptFailedPayload(current.driverId(), current.routeId(),
                    failed.operation().name(), failed.attempt());
        }

        if (event instanceof DeliveryExecutionEvent execution) {
            var current = execution.assignment();
            return new AssignedPayload(current.driverId(), current.routeId());
        }

        if (event instanceof DeliveryCancelled cancelled) {
            return new CancelledPayload(
                    cancelled.cancellation().reason()
            );
        }

        throw new IllegalArgumentException(
                "Unsupported event type: " + event.eventType()
        );
    }

    private record CreatedPayload(
            String reference,
            String clientId,
            Stop pickup,
            Stop destination,
            Parcel parcel
    ) {
    }

    private record AssignedPayload(UUID driverId, UUID routeId) {}

    private record AttemptFailedPayload(UUID driverId, UUID routeId, String operation, int attempt) {}

    private record ReassignedPayload(UUID previousDriverId, UUID previousRouteId,
                                     UUID driverId, UUID routeId) {}

    private record ResumedPayload(UUID previousDriverId, UUID previousRouteId,
                                  UUID driverId, UUID routeId, Instant estimatedArrivalAt) {}

    private record CancelledPayload(CancellationReason reason) {
    }

    private record Stop(Address address, TimeWindow timeWindow) {

        static Stop of(DeliveryPoint point) {
            return new Stop(point.address(), point.timeWindow());
        }
    }
}
