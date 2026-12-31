package com.logiflow.delivery.infrastructure.persistence.event;

import com.logiflow.delivery.domain.event.DeliveryAssigned;
import com.logiflow.delivery.domain.event.DeliveryAttemptFailed;
import com.logiflow.delivery.domain.event.DeliveryCancelled;
import com.logiflow.delivery.domain.event.DeliveryCollected;
import com.logiflow.delivery.domain.event.DeliveryCompleted;
import com.logiflow.delivery.domain.event.DeliveryCreated;
import com.logiflow.delivery.domain.event.DeliveryDropOffReached;
import com.logiflow.delivery.domain.event.DeliveryDropOffStarted;
import com.logiflow.delivery.domain.event.DeliveryEvent;
import com.logiflow.delivery.domain.event.DeliveryExecutionEvent;
import com.logiflow.delivery.domain.event.DeliveryFailed;
import com.logiflow.delivery.domain.event.DeliveryInterrupted;
import com.logiflow.delivery.domain.event.DeliveryPickupReached;
import com.logiflow.delivery.domain.event.DeliveryPickupStarted;
import com.logiflow.delivery.domain.event.DeliveryReassigned;
import com.logiflow.delivery.domain.event.DeliveryRecipientVerified;
import com.logiflow.delivery.domain.event.DeliveryResumed;
import com.logiflow.delivery.domain.event.DeliveryReturnReached;
import com.logiflow.delivery.domain.event.DeliveryReturnRequired;
import com.logiflow.delivery.domain.event.DeliveryReturnStarted;
import com.logiflow.delivery.domain.event.DeliveryReturned;
import com.logiflow.delivery.domain.event.metadata.EventMetadata;
import com.logiflow.delivery.domain.model.enums.CancellationReason;
import com.logiflow.delivery.domain.model.enums.DeliveryOperation;
import com.logiflow.delivery.domain.model.valueobjects.CancellationDetails;
import com.logiflow.delivery.domain.model.valueobjects.DeliveryAssignment;
import com.logiflow.delivery.domain.model.valueobjects.Money;
import com.logiflow.delivery.domain.model.valueobjects.Parcel;
import com.logiflow.delivery.domain.model.valueobjects.location.DeliveryPoint;

import org.springframework.stereotype.Component;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Component
public class DeliveryEventSerializer {

    private final JsonMapper jsonMapper =
            JsonMapper.builder().build();

    public String serialize(DeliveryEvent event) {

        Objects.requireNonNull(event, "event");

        if (event instanceof DeliveryCreated created) {

            DeliveryCreatedPayload payload =
                    new DeliveryCreatedPayload(
                            created.clientId(),
                            created.reference(),
                            created.pickup(),
                            created.destination(),
                            created.parcel(),
                            created.quoteId(),
                            created.price()
                    );

            return jsonMapper.writeValueAsString(payload);
        }

        if (event instanceof DeliveryAssigned assigned) {
            var current = assigned.assignment();
            return jsonMapper.writeValueAsString(new AssignedPayload(
                    current.driverId(), current.routeId()));
        }

        if (event instanceof DeliveryReassigned reassigned) {
            var previous = reassigned.previousAssignment();
            var current = reassigned.assignment();
            return jsonMapper.writeValueAsString(new ReassignedPayload(
                    previous.driverId(), previous.routeId(), current.driverId(), current.routeId()));
        }

        if (event instanceof DeliveryResumed resumed) {
            var previous = resumed.previousAssignment();
            var current = resumed.assignment();
            return jsonMapper.writeValueAsString(new ResumedPayload(
                    previous.driverId(), previous.routeId(), current.driverId(), current.routeId(),
                    resumed.estimatedArrivalAt()));
        }

        if (event instanceof DeliveryAttemptFailed failed) {
            var current = failed.assignment();
            return jsonMapper.writeValueAsString(new AttemptFailedPayload(
                    current.driverId(), current.routeId(), failed.operation(), failed.attempt()));
        }

        if (event instanceof DeliveryExecutionEvent execution) {
            var current = execution.assignment();
            return jsonMapper.writeValueAsString(new AssignedPayload(
                    current.driverId(), current.routeId()));
        }

        if (event instanceof DeliveryCancelled cancelled) {

            DeliveryCancelledPayload payload =
                    new DeliveryCancelledPayload(
                            cancelled.cancellation().reason(),
                            cancelled.cancellation().comment()
                    );

            return jsonMapper.writeValueAsString(payload);
        }

        throw new IllegalArgumentException(
                "Unsupported event type: " + event.eventType()
        );
    }

    public DeliveryEvent deserialize(
            String eventType,
            EventMetadata metadata,
            String payload
    ) {

        Objects.requireNonNull(eventType, "eventType");
        Objects.requireNonNull(metadata, "metadata");
        Objects.requireNonNull(payload, "payload");

        return switch (eventType) {

            case DeliveryCreated.TYPE ->
                    deserializeCreated(metadata, payload);

            case DeliveryAssigned.TYPE ->
                    new DeliveryAssigned(metadata, readAssignment(payload));

            case DeliveryPickupStarted.TYPE ->
                    new DeliveryPickupStarted(metadata, readAssignment(payload));

            case DeliveryPickupReached.TYPE ->
                    new DeliveryPickupReached(metadata, readAssignment(payload));

            case DeliveryCollected.TYPE ->
                    new DeliveryCollected(metadata, readAssignment(payload));

            case DeliveryDropOffStarted.TYPE ->
                    new DeliveryDropOffStarted(metadata, readAssignment(payload));

            case DeliveryDropOffReached.TYPE ->
                    new DeliveryDropOffReached(metadata, readAssignment(payload));

            case DeliveryRecipientVerified.TYPE ->
                    new DeliveryRecipientVerified(metadata, readAssignment(payload));

            case DeliveryCompleted.TYPE ->
                    new DeliveryCompleted(metadata, readAssignment(payload));

            case DeliveryInterrupted.TYPE ->
                    new DeliveryInterrupted(metadata, readAssignment(payload));

            case DeliveryAttemptFailed.TYPE -> {
                var data = read(payload, AttemptFailedPayload.class);
                if (data == null || data.driverId() == null || data.routeId() == null
                        || data.operation() == null || data.attempt() == null) {
                    throw new IllegalArgumentException("Incomplete failed attempt payload");
                }
                yield new DeliveryAttemptFailed(metadata,
                        new DeliveryAssignment(data.driverId(), data.routeId()),
                        data.operation(), data.attempt());
            }

            case DeliveryReturnRequired.TYPE ->
                    new DeliveryReturnRequired(metadata, readAssignment(payload));

            case DeliveryReturnStarted.TYPE ->
                    new DeliveryReturnStarted(metadata, readAssignment(payload));

            case DeliveryReturnReached.TYPE ->
                    new DeliveryReturnReached(metadata, readAssignment(payload));

            case DeliveryReturned.TYPE ->
                    new DeliveryReturned(metadata, readAssignment(payload));

            case DeliveryFailed.TYPE ->
                    new DeliveryFailed(metadata, readAssignment(payload));

            case DeliveryReassigned.TYPE -> {
                var data = read(payload, ReassignedPayload.class);
                if (data == null || data.previousDriverId() == null || data.previousRouteId() == null
                        || data.driverId() == null || data.routeId() == null) {
                    throw new IllegalArgumentException("Incomplete reassignment payload");
                }
                yield new DeliveryReassigned(metadata,
                        new DeliveryAssignment(data.previousDriverId(), data.previousRouteId()),
                        new DeliveryAssignment(data.driverId(), data.routeId()));
            }

            case DeliveryResumed.TYPE -> {
                var data = read(payload, ResumedPayload.class);
                if (data == null || data.previousDriverId() == null || data.previousRouteId() == null
                        || data.driverId() == null || data.routeId() == null
                        || data.estimatedArrivalAt() == null) {
                    throw new IllegalArgumentException("Incomplete resumption payload");
                }
                yield new DeliveryResumed(metadata,
                        new DeliveryAssignment(data.previousDriverId(), data.previousRouteId()),
                        new DeliveryAssignment(data.driverId(), data.routeId()),
                        data.estimatedArrivalAt());
            }

            case DeliveryCancelled.TYPE ->
                    deserializeCancelled(metadata, payload);

            default -> throw new IllegalArgumentException(
                    "Unsupported event type: " + eventType
            );
        };
    }

    private DeliveryCreated deserializeCreated(
            EventMetadata metadata,
            String payload
    ) {

        DeliveryCreatedPayload data =
                read(payload, DeliveryCreatedPayload.class);

        if (data == null) {
            throw new IllegalArgumentException(
                    "Creation payload cannot be null"
            );
        }

        // A stored payload missing schema 2 data is invalid, not a programming error.
        if (data.pickup() == null || data.destination() == null || data.parcel() == null
                || data.quoteId() == null || data.price() == null) {
            throw new IllegalArgumentException(
                    "Creation payload is incomplete for schema " + metadata.eventSchemaVersion()
            );
        }

        return new DeliveryCreated(
                metadata,
                data.clientId(),
                data.reference(),
                data.pickup(),
                data.destination(),
                data.parcel(),
                data.quoteId(),
                data.price()
        );
    }

    private DeliveryCancelled deserializeCancelled(
            EventMetadata metadata,
            String payload
    ) {

        DeliveryCancelledPayload data =
                read(payload, DeliveryCancelledPayload.class);

        if (data == null) {
            throw new IllegalArgumentException(
                    "Cancellation payload cannot be null"
            );
        }

        return new DeliveryCancelled(
                metadata,
                new CancellationDetails(data.reason(), data.comment())
        );
    }

    private DeliveryAssignment readAssignment(String payload) {
        var data = read(payload, AssignedPayload.class);
        if (data == null || data.driverId() == null || data.routeId() == null) {
            throw new IllegalArgumentException("Incomplete assignment payload");
        }
        return new DeliveryAssignment(data.driverId(), data.routeId());
    }

    // Malformed JSON or an unknown code is an invalid stored payload, not a technical failure.
    private <T> T read(String payload, Class<T> type) {
        try {
            return jsonMapper.readValue(payload, type);
        } catch (JacksonException exception) {
            throw new IllegalArgumentException(
                    "Invalid event payload", exception
            );
        }
    }

    private record AssignedPayload(UUID driverId, UUID routeId) {}

    private record AttemptFailedPayload(UUID driverId, UUID routeId,
                                        DeliveryOperation operation, Integer attempt) {}

    private record ReassignedPayload(UUID previousDriverId, UUID previousRouteId,
                                     UUID driverId, UUID routeId) {}

    private record ResumedPayload(UUID previousDriverId, UUID previousRouteId,
                                  UUID driverId, UUID routeId, Instant estimatedArrivalAt) {}

    private record DeliveryCancelledPayload(
            CancellationReason reason,
            String comment
    ) {
    }

    private record DeliveryCreatedPayload(
            String clientId,
            String reference,
            DeliveryPoint pickup,
            DeliveryPoint destination,
            Parcel parcel,
            UUID quoteId,
            Money price
    ) {
    }
}
