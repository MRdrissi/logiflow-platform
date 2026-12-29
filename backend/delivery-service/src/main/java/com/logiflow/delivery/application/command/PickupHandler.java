package com.logiflow.delivery.application.command;

import com.logiflow.delivery.application.code.CodeStatus;
import com.logiflow.delivery.application.code.OneTimeCodes;
import com.logiflow.delivery.domain.command.ReachPickup;
import com.logiflow.delivery.domain.event.DeliveryEvent;
import com.logiflow.delivery.domain.event.DeliveryPickupReached;
import com.logiflow.delivery.domain.exception.delivery.DeliveryNotFoundException;
import com.logiflow.delivery.domain.exception.delivery.InvalidDeliveryStateException;
import com.logiflow.delivery.domain.model.entities.Delivery;
import com.logiflow.delivery.domain.model.enums.CodePurpose;
import com.logiflow.delivery.domain.model.enums.DeliveryStatus;
import com.logiflow.delivery.domain.model.enums.ExecutionStep;
import com.logiflow.delivery.domain.repository.DeliveryEventStore;
import com.logiflow.delivery.domain.repository.DriverContactStore;
import com.logiflow.delivery.dto.PickupView;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

// Actions of the assigned driver at the pickup. The rank and the shift were checked
// by the driver service at the departure.
@Service
@Transactional(isolation = Isolation.READ_COMMITTED)
public class PickupHandler {

    private final DeliveryEventStore store;
    private final DriverContactStore drivers;
    private final OneTimeCodes codes;
    private final Clock clock;

    public PickupHandler(
            DeliveryEventStore store, DriverContactStore drivers, OneTimeCodes codes, Clock clock
    ) {
        this.store = store;
        this.drivers = drivers;
        this.codes = codes;
        this.clock = clock;
    }

    public PickupView find(String accountId, UUID deliveryId) {
        Pickup pickup = load(accountId, deliveryId);
        return view(pickup, codes.status(deliveryId, CodePurpose.PICKUP).orElse(null));
    }

    // The arrival and its code are saved together. A repeated arrival changes nothing
    // and sends no other code.
    public PickupView arrive(String accountId, UUID deliveryId) {

        Pickup pickup = load(accountId, deliveryId);
        Delivery delivery = pickup.delivery();

        if (delivery.step() == ExecutionStep.PICKUP_REACHED) {
            return view(pickup, codes.status(deliveryId, CodePurpose.PICKUP).orElse(null));
        }

        DeliveryPickupReached event = delivery.reachPickup(
                new ReachPickup(UUID.randomUUID(), deliveryId, delivery.version(),
                        delivery.assignment().driverId()),
                UUID.randomUUID(), clock.instant());

        store.append(event);

        return view(new Pickup(delivery.apply(event), event.metadata().occurredAt()),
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

    private record Pickup(Delivery delivery, Instant arrivedAt) {
    }

    // A delivery of another driver stays unknown to the caller.
    private Pickup load(String accountId, UUID deliveryId) {

        UUID driverId = drivers.findDriverId(accountId)
                .orElseThrow(() -> new DeliveryNotFoundException(deliveryId));
        List<DeliveryEvent> events = store.loadEvents(deliveryId);

        if (events.isEmpty()) {
            throw new DeliveryNotFoundException(deliveryId);
        }

        Delivery delivery = Delivery.rehydrate(events);

        if (delivery.assignment() == null || !delivery.assignment().driverId().equals(driverId)) {
            throw new DeliveryNotFoundException(deliveryId);
        }
        if (delivery.status() != DeliveryStatus.PICKING_UP) {
            throw new InvalidDeliveryStateException("The delivery is not being picked up");
        }

        Instant arrivedAt = events.stream()
                .filter(DeliveryPickupReached.class::isInstance)
                .map(event -> event.metadata().occurredAt())
                .findFirst().orElse(null);

        return new Pickup(delivery, arrivedAt);
    }

    private static PickupView view(Pickup pickup, CodeStatus code) {
        Delivery delivery = pickup.delivery();
        return new PickupView(delivery.id(), delivery.reference(), delivery.status(),
                pickup.arrivedAt(), delivery.parcel(), code);
    }
}
