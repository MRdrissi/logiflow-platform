package com.logiflow.delivery.application.command;

import com.logiflow.delivery.application.code.CodeStatus;
import com.logiflow.delivery.application.code.OneTimeCodes;
import com.logiflow.delivery.application.command.DriverDeliveries.Execution;
import com.logiflow.delivery.domain.command.ConfirmReturn;
import com.logiflow.delivery.domain.command.FailDelivery;
import com.logiflow.delivery.domain.command.ReachReturn;
import com.logiflow.delivery.domain.event.DeliveryFailed;
import com.logiflow.delivery.domain.event.DeliveryReturnReached;
import com.logiflow.delivery.domain.event.DeliveryReturnRequired;
import com.logiflow.delivery.domain.event.DeliveryReturnStarted;
import com.logiflow.delivery.domain.event.DeliveryReturned;
import com.logiflow.delivery.domain.exception.code.CodeRefusedException;
import com.logiflow.delivery.domain.exception.code.CodeRefusedException.Reason;
import com.logiflow.delivery.domain.exception.delivery.InvalidDeliveryStateException;
import com.logiflow.delivery.domain.model.entities.Delivery;
import com.logiflow.delivery.domain.model.enums.CodePurpose;
import com.logiflow.delivery.domain.model.enums.ExecutionStep;
import com.logiflow.delivery.domain.model.valueobjects.location.DeliveryPoint;
import com.logiflow.delivery.domain.repository.DeliveryEventStore;
import com.logiflow.delivery.dto.ReturnView;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

// Actions of the driver who gives an undelivered parcel back to its sender. The rank was
// checked by the driver service at the departure.
@Service
@Transactional(isolation = Isolation.READ_COMMITTED)
public class ReturnHandler {

    private final DeliveryEventStore store;
    private final DriverDeliveries deliveries;
    private final OneTimeCodes codes;
    private final Clock clock;

    ReturnHandler(
            DeliveryEventStore store, DriverDeliveries deliveries, OneTimeCodes codes, Clock clock
    ) {
        this.store = store;
        this.deliveries = deliveries;
        this.codes = codes;
        this.clock = clock;
    }

    public ReturnView find(String accountId, UUID deliveryId) {
        return current(load(accountId, deliveryId));
    }

    // The arrival and the code of the sender are saved together. A repeated arrival
    // changes nothing and sends no other code.
    public ReturnView arrive(String accountId, UUID deliveryId) {

        Return parcel = load(accountId, deliveryId);
        Delivery delivery = parcel.delivery();

        if (parcel.arrivedAt() != null) {
            return current(parcel);
        }

        DeliveryReturnReached event = delivery.reachReturn(
                new ReachReturn(UUID.randomUUID(), deliveryId, delivery.version(),
                        delivery.assignment().driverId()),
                UUID.randomUUID(), clock.instant());

        store.append(event);

        return view(new Return(delivery.apply(event), parcel.requiredAt(), parcel.startedAt(),
                event.metadata().occurredAt(), null), codes.start(delivery, CodePurpose.RETURN));
    }

    public ReturnView resendCode(String accountId, UUID deliveryId) {

        Return parcel = load(accountId, deliveryId);
        Delivery delivery = parcel.delivery();

        if (delivery.step() != ExecutionStep.RETURN_REACHED || delivery.interrupted()) {
            throw new InvalidDeliveryStateException("The driver is not at the sender");
        }

        return view(parcel, codes.send(delivery, CodePurpose.RETURN));
    }

    // The code of the sender proves the return, and only then does the system close the
    // delivery. A refused code commits too, so that its error is counted.
    @Transactional(isolation = Isolation.READ_COMMITTED, noRollbackFor = CodeRefusedException.class)
    public ReturnView confirm(String accountId, UUID deliveryId, String value) {

        // Locks the code before the delivery is read, as for the collection.
        boolean repeated = codes.wasUsedWith(deliveryId, CodePurpose.RETURN, value);

        Return parcel = load(accountId, deliveryId);
        Delivery delivery = parcel.delivery();

        if (parcel.returnedAt() != null) {
            if (repeated) {
                return current(parcel);
            }
            throw new CodeRefusedException(Reason.ALREADY_USED);
        }

        // Refused before the code is tried when the driver has not arrived.
        Instant now = clock.instant();
        DeliveryReturned returned = delivery.confirmReturn(
                new ConfirmReturn(UUID.randomUUID(), deliveryId, delivery.version(),
                        delivery.assignment().driverId()),
                UUID.randomUUID(), now);

        codes.verify(deliveryId, CodePurpose.RETURN, value).requireAccepted();
        store.append(returned);

        delivery = delivery.apply(returned);
        DeliveryFailed failed = delivery.fail(
                new FailDelivery(UUID.randomUUID(), deliveryId, delivery.version(), delivery.assignment()),
                UUID.randomUUID(), now);
        store.append(failed);

        return view(new Return(delivery.apply(failed), parcel.requiredAt(), parcel.startedAt(),
                parcel.arrivedAt(), now), null);
    }

    private record Return(Delivery delivery, Instant requiredAt, Instant startedAt,
                          Instant arrivedAt, Instant returnedAt) {
    }

    private Return load(String accountId, UUID deliveryId) {

        Execution execution = deliveries.loadOrClosed(accountId, deliveryId);
        Instant returnedAt = execution.timeOf(DeliveryReturned.class);

        if (!execution.delivery().returning() && returnedAt == null) {
            throw new InvalidDeliveryStateException("The parcel has no return");
        }

        return new Return(execution.delivery(), execution.timeOf(DeliveryReturnRequired.class),
                execution.timeOf(DeliveryReturnStarted.class),
                execution.timeOf(DeliveryReturnReached.class), returnedAt);
    }

    private ReturnView current(Return parcel) {
        // The code of a failed attempt no longer counts.
        return view(parcel, parcel.arrivedAt() == null || parcel.returnedAt() != null ? null
                : codes.status(parcel.delivery().id(), CodePurpose.RETURN).orElse(null));
    }

    private static ReturnView view(Return parcel, CodeStatus code) {
        Delivery delivery = parcel.delivery();
        // The sender is no longer contacted once the parcel is given back.
        DeliveryPoint sender = parcel.returnedAt() == null ? delivery.pickup() : null;
        return new ReturnView(delivery.id(), delivery.reference(), delivery.status(),
                parcel.requiredAt(), parcel.startedAt(), parcel.arrivedAt(),
                parcel.returnedAt(), delivery.parcel(),
                sender == null ? null : sender.contact(),
                sender == null ? null : sender.instructions(), code);
    }
}
