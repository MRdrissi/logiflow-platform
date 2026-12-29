package com.logiflow.delivery.application.command;

import com.logiflow.delivery.application.code.CodeStatus;
import com.logiflow.delivery.application.code.OneTimeCodes;
import com.logiflow.delivery.application.command.DriverDeliveries.Execution;
import com.logiflow.delivery.domain.command.ReachDropOff;
import com.logiflow.delivery.domain.event.DeliveryDropOffReached;
import com.logiflow.delivery.domain.event.DeliveryDropOffStarted;
import com.logiflow.delivery.domain.exception.delivery.InvalidDeliveryStateException;
import com.logiflow.delivery.domain.model.entities.Delivery;
import com.logiflow.delivery.domain.model.enums.CodePurpose;
import com.logiflow.delivery.domain.model.enums.DeliveryStatus;
import com.logiflow.delivery.domain.model.enums.ExecutionStep;
import com.logiflow.delivery.domain.repository.DeliveryEventStore;
import com.logiflow.delivery.dto.DropOffView;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

// Actions at the drop-off of the driver who has the parcel. The rank was checked by the
// driver service at the departure.
@Service
@Transactional(isolation = Isolation.READ_COMMITTED)
public class DropOffHandler {

    private final DeliveryEventStore store;
    private final DriverDeliveries deliveries;
    private final OneTimeCodes codes;
    private final Clock clock;

    DropOffHandler(
            DeliveryEventStore store, DriverDeliveries deliveries, OneTimeCodes codes, Clock clock
    ) {
        this.store = store;
        this.deliveries = deliveries;
        this.codes = codes;
        this.clock = clock;
    }

    public DropOffView find(String accountId, UUID deliveryId) {
        return current(load(accountId, deliveryId));
    }

    // The arrival and the code of the recipient are saved together. A repeated arrival
    // changes nothing and sends no other code.
    public DropOffView arrive(String accountId, UUID deliveryId) {

        DropOff dropOff = load(accountId, deliveryId);
        Delivery delivery = dropOff.delivery();

        if (delivery.step() == ExecutionStep.DROP_OFF_REACHED) {
            return current(dropOff);
        }

        DeliveryDropOffReached event = delivery.reachDropOff(
                new ReachDropOff(UUID.randomUUID(), deliveryId, delivery.version(),
                        delivery.assignment().driverId()),
                UUID.randomUUID(), clock.instant());

        store.append(event);

        return view(new DropOff(delivery.apply(event), dropOff.startedAt(),
                event.metadata().occurredAt()), codes.send(delivery, CodePurpose.DROP_OFF));
    }

    public DropOffView resendCode(String accountId, UUID deliveryId) {

        DropOff dropOff = load(accountId, deliveryId);
        Delivery delivery = dropOff.delivery();

        if (delivery.step() != ExecutionStep.DROP_OFF_REACHED || delivery.interrupted()) {
            throw new InvalidDeliveryStateException("The driver is not at the drop-off");
        }

        return view(dropOff, codes.send(delivery, CodePurpose.DROP_OFF));
    }

    private record DropOff(Delivery delivery, Instant startedAt, Instant arrivedAt) {
    }

    private DropOff load(String accountId, UUID deliveryId) {

        Execution execution = deliveries.load(accountId, deliveryId);

        if (execution.delivery().status() != DeliveryStatus.IN_TRANSIT) {
            throw new InvalidDeliveryStateException("The driver does not have the parcel");
        }

        return new DropOff(execution.delivery(), execution.timeOf(DeliveryDropOffStarted.class),
                execution.timeOf(DeliveryDropOffReached.class));
    }

    private DropOffView current(DropOff dropOff) {
        return view(dropOff,
                codes.status(dropOff.delivery().id(), CodePurpose.DROP_OFF).orElse(null));
    }

    private static DropOffView view(DropOff dropOff, CodeStatus code) {
        Delivery delivery = dropOff.delivery();
        return new DropOffView(delivery.id(), delivery.reference(), delivery.status(),
                dropOff.startedAt(), dropOff.arrivedAt(), delivery.parcel(), code);
    }
}
