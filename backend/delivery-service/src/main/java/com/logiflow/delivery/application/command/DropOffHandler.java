package com.logiflow.delivery.application.command;

import com.logiflow.delivery.application.code.CodeStatus;
import com.logiflow.delivery.application.code.OneTimeCodes;
import com.logiflow.delivery.application.command.DriverDeliveries.Execution;
import com.logiflow.delivery.domain.command.CompleteDelivery;
import com.logiflow.delivery.domain.command.ReachDropOff;
import com.logiflow.delivery.domain.command.VerifyRecipient;
import com.logiflow.delivery.domain.event.DeliveryCompleted;
import com.logiflow.delivery.domain.event.DeliveryDropOffReached;
import com.logiflow.delivery.domain.event.DeliveryDropOffStarted;
import com.logiflow.delivery.domain.event.DeliveryRecipientVerified;
import com.logiflow.delivery.domain.exception.code.CodeRefusedException;
import com.logiflow.delivery.domain.exception.code.CodeRefusedException.Reason;
import com.logiflow.delivery.domain.exception.delivery.InvalidDeliveryStateException;
import com.logiflow.delivery.domain.model.entities.Delivery;
import com.logiflow.delivery.domain.model.enums.CodePurpose;
import com.logiflow.delivery.domain.model.enums.DeliveryStatus;
import com.logiflow.delivery.domain.model.enums.ExecutionStep;
import com.logiflow.delivery.domain.model.valueobjects.location.DeliveryPoint;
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

        if (dropOff.arrivedAt() != null) {
            return current(dropOff);
        }

        DeliveryDropOffReached event = delivery.reachDropOff(
                new ReachDropOff(UUID.randomUUID(), deliveryId, delivery.version(),
                        delivery.assignment().driverId()),
                UUID.randomUUID(), clock.instant());

        store.append(event);

        return view(new DropOff(delivery.apply(event), dropOff.startedAt(),
                event.metadata().occurredAt(), null, null), codes.start(delivery, CodePurpose.DROP_OFF));
    }

    public DropOffView resendCode(String accountId, UUID deliveryId) {

        DropOff dropOff = load(accountId, deliveryId);
        Delivery delivery = dropOff.delivery();

        if (delivery.step() != ExecutionStep.DROP_OFF_REACHED || delivery.interrupted()) {
            throw new InvalidDeliveryStateException("The driver is not at the drop-off");
        }

        return view(dropOff, codes.send(delivery, CodePurpose.DROP_OFF));
    }

    // The code and its event are saved together. The parcel is not handed over yet: the
    // delivery stays in transit. A refused code commits too, so that its error is counted.
    @Transactional(isolation = Isolation.READ_COMMITTED, noRollbackFor = CodeRefusedException.class)
    public DropOffView verify(String accountId, UUID deliveryId, String value) {

        // Locks the code before the delivery is read, as for the collection.
        boolean repeated = codes.wasUsedWith(deliveryId, CodePurpose.DROP_OFF, value);

        DropOff dropOff = load(accountId, deliveryId);
        Delivery delivery = dropOff.delivery();

        if (dropOff.verifiedAt() != null) {
            if (repeated) {
                return current(dropOff);
            }
            throw new CodeRefusedException(Reason.ALREADY_USED);
        }

        // Refused before the code is tried when the driver has not arrived.
        DeliveryRecipientVerified event = delivery.verifyRecipient(
                new VerifyRecipient(UUID.randomUUID(), deliveryId, delivery.version(),
                        delivery.assignment().driverId()),
                UUID.randomUUID(), clock.instant());

        codes.verify(deliveryId, CodePurpose.DROP_OFF, value).requireAccepted();
        store.append(event);

        return view(new DropOff(delivery.apply(event), dropOff.startedAt(), dropOff.arrivedAt(),
                event.metadata().occurredAt(), null), null);
    }

    // The parcel changes hands: the delivery is closed and the driver leaves its charge.
    // Without this confirmation, it stays open and the driver keeps the parcel.
    public DropOffView confirm(String accountId, UUID deliveryId) {

        // Locks the code before the delivery is read: the second of two simultaneous
        // confirmations then sees the handover of the first one.
        codes.status(deliveryId, CodePurpose.DROP_OFF);

        DropOff dropOff = load(accountId, deliveryId);
        Delivery delivery = dropOff.delivery();

        if (dropOff.deliveredAt() != null) {
            return current(dropOff);
        }

        DeliveryCompleted event = delivery.complete(
                new CompleteDelivery(UUID.randomUUID(), deliveryId, delivery.version(),
                        delivery.assignment().driverId()),
                UUID.randomUUID(), clock.instant());

        store.append(event);

        return view(new DropOff(delivery.apply(event), dropOff.startedAt(), dropOff.arrivedAt(),
                dropOff.verifiedAt(), event.metadata().occurredAt()), null);
    }

    private record DropOff(Delivery delivery, Instant startedAt, Instant arrivedAt,
                           Instant verifiedAt, Instant deliveredAt) {
    }

    private DropOff load(String accountId, UUID deliveryId) {

        Execution execution = deliveries.loadOrClosed(accountId, deliveryId);
        DeliveryStatus status = execution.delivery().status();

        if (status != DeliveryStatus.IN_TRANSIT && status != DeliveryStatus.DELIVERED) {
            throw new InvalidDeliveryStateException("The driver does not have the parcel");
        }
        if (execution.delivery().returning()) {
            throw new InvalidDeliveryStateException("The parcel must go back to its sender");
        }

        return new DropOff(execution.delivery(), execution.timeOf(DeliveryDropOffStarted.class),
                execution.timeOf(DeliveryDropOffReached.class),
                execution.timeOf(DeliveryRecipientVerified.class),
                execution.timeOf(DeliveryCompleted.class));
    }

    private DropOffView current(DropOff dropOff) {
        // The code of a failed attempt no longer counts.
        return view(dropOff, dropOff.arrivedAt() == null || dropOff.verifiedAt() != null ? null
                : codes.status(dropOff.delivery().id(), CodePurpose.DROP_OFF).orElse(null));
    }

    private static DropOffView view(DropOff dropOff, CodeStatus code) {
        Delivery delivery = dropOff.delivery();
        // The recipient is no longer contacted after the handover.
        DeliveryPoint recipient = dropOff.deliveredAt() == null ? delivery.destination() : null;
        return new DropOffView(delivery.id(), delivery.reference(), delivery.status(),
                dropOff.startedAt(), dropOff.arrivedAt(), dropOff.verifiedAt(),
                dropOff.deliveredAt(), delivery.parcel(),
                recipient == null ? null : recipient.contact(),
                recipient == null ? null : recipient.instructions(), code);
    }
}
