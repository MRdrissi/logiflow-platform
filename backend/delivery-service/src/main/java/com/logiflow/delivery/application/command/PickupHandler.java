package com.logiflow.delivery.application.command;

import com.logiflow.delivery.application.code.CodeCheck;
import com.logiflow.delivery.application.code.CodeStatus;
import com.logiflow.delivery.application.code.OneTimeCodes;
import com.logiflow.delivery.application.command.DriverDeliveries.Execution;
import com.logiflow.delivery.domain.command.CollectParcel;
import com.logiflow.delivery.domain.command.ReachPickup;
import com.logiflow.delivery.domain.event.DeliveryCollected;
import com.logiflow.delivery.domain.event.DeliveryPickupReached;
import com.logiflow.delivery.domain.exception.code.CodeRefusedException;
import com.logiflow.delivery.domain.exception.code.CodeRefusedException.Reason;
import com.logiflow.delivery.domain.exception.delivery.InvalidDeliveryStateException;
import com.logiflow.delivery.domain.model.entities.Delivery;
import com.logiflow.delivery.domain.model.enums.CodePurpose;
import com.logiflow.delivery.domain.model.enums.DeliveryStatus;
import com.logiflow.delivery.domain.model.enums.ExecutionStep;
import com.logiflow.delivery.domain.repository.DeliveryEventStore;
import com.logiflow.delivery.dto.PickupView;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

// Actions of the assigned driver at the pickup. The rank and the shift were checked
// by the driver service at the departure.
@Service
@Transactional(isolation = Isolation.READ_COMMITTED)
public class PickupHandler {

    private final DeliveryEventStore store;
    private final DriverDeliveries deliveries;
    private final OneTimeCodes codes;
    private final Clock clock;

    PickupHandler(
            DeliveryEventStore store, DriverDeliveries deliveries, OneTimeCodes codes, Clock clock
    ) {
        this.store = store;
        this.deliveries = deliveries;
        this.codes = codes;
        this.clock = clock;
    }

    public PickupView find(String accountId, UUID deliveryId) {
        return current(load(accountId, deliveryId));
    }

    // The arrival and its code are saved together. A repeated arrival changes nothing
    // and sends no other code.
    public PickupView arrive(String accountId, UUID deliveryId) {

        Pickup pickup = load(accountId, deliveryId);
        Delivery delivery = pickup.delivery();

        if (delivery.step() == ExecutionStep.PICKUP_REACHED) {
            return current(pickup);
        }

        DeliveryPickupReached event = delivery.reachPickup(
                new ReachPickup(UUID.randomUUID(), deliveryId, delivery.version(),
                        delivery.assignment().driverId()),
                UUID.randomUUID(), clock.instant());

        store.append(event);

        return view(new Pickup(delivery.apply(event), event.metadata().occurredAt(), null),
                codes.send(delivery, CodePurpose.PICKUP));
    }

    public PickupView resendCode(String accountId, UUID deliveryId) {

        Pickup pickup = load(accountId, deliveryId);
        Delivery delivery = pickup.delivery();

        if (delivery.step() != ExecutionStep.PICKUP_REACHED || delivery.interrupted()) {
            throw new InvalidDeliveryStateException("The driver is not at the pickup");
        }

        return view(pickup, codes.send(delivery, CodePurpose.PICKUP));
    }

    // The code, the collection and its event are saved together. A refused code commits
    // too, so that its error is counted.
    @Transactional(isolation = Isolation.READ_COMMITTED, noRollbackFor = CodeRefusedException.class)
    public PickupView confirm(String accountId, UUID deliveryId, String value) {

        // Locks the code before the delivery is read: the second of two simultaneous
        // confirmations then sees the collection of the first one.
        boolean repeated = codes.wasUsedWith(deliveryId, CodePurpose.PICKUP, value);

        Pickup pickup = load(accountId, deliveryId);
        Delivery delivery = pickup.delivery();

        if (pickup.collectedAt() != null) {
            if (repeated) {
                return current(pickup);
            }
            throw new CodeRefusedException(Reason.ALREADY_USED);
        }

        // Refused before the code is tried when the driver has not arrived.
        DeliveryCollected event = delivery.collect(
                new CollectParcel(UUID.randomUUID(), deliveryId, delivery.version(),
                        delivery.assignment().driverId()),
                UUID.randomUUID(), clock.instant());

        requireAccepted(codes.verify(deliveryId, CodePurpose.PICKUP, value));
        store.append(event);

        return view(new Pickup(delivery.apply(event), pickup.arrivedAt(),
                event.metadata().occurredAt()), null);
    }

    private static void requireAccepted(CodeCheck check) {
        switch (check.result()) {
            case ACCEPTED -> { }
            // The third error blocks the code at once.
            case WRONG -> throw new CodeRefusedException(
                    check.attemptsLeft() == 0 ? Reason.BLOCKED : Reason.WRONG);
            case EXPIRED -> throw new CodeRefusedException(Reason.EXPIRED);
            case BLOCKED -> throw new CodeRefusedException(Reason.BLOCKED);
            case ALREADY_USED -> throw new CodeRefusedException(Reason.ALREADY_USED);
            case NOT_SENT -> throw new IllegalStateException("An arrival always sends a code");
        }
    }

    private record Pickup(Delivery delivery, Instant arrivedAt, Instant collectedAt) {
    }

    private Pickup load(String accountId, UUID deliveryId) {

        Execution execution = deliveries.load(accountId, deliveryId);

        if (execution.delivery().status() == DeliveryStatus.SCHEDULED) {
            throw new InvalidDeliveryStateException("The driver has not left for the pickup");
        }

        return new Pickup(execution.delivery(), execution.timeOf(DeliveryPickupReached.class),
                execution.timeOf(DeliveryCollected.class));
    }

    private PickupView current(Pickup pickup) {
        return view(pickup, pickup.collectedAt() != null ? null
                : codes.status(pickup.delivery().id(), CodePurpose.PICKUP).orElse(null));
    }

    private static PickupView view(Pickup pickup, CodeStatus code) {
        Delivery delivery = pickup.delivery();
        return new PickupView(delivery.id(), delivery.reference(), delivery.status(),
                pickup.arrivedAt(), pickup.collectedAt(), delivery.parcel(), code);
    }
}
