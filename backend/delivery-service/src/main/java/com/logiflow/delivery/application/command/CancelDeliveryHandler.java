package com.logiflow.delivery.application.command;

import com.logiflow.delivery.application.idempotency.CommandFingerprint;
import com.logiflow.delivery.application.idempotency.CommandIdempotency;
import com.logiflow.delivery.application.idempotency.receipt.CommandReceipt;
import com.logiflow.delivery.domain.command.CancelDelivery;
import com.logiflow.delivery.domain.event.DeliveryCancelled;
import com.logiflow.delivery.domain.exception.delivery.DeliveryNotFoundException;
import com.logiflow.delivery.domain.model.entities.Delivery;
import com.logiflow.delivery.domain.repository.DeliveryEventStore;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Service
public class CancelDeliveryHandler {

    private static final String COMMAND_TYPE =
            "CancelDelivery";

    private final DeliveryEventStore eventStore;
    private final CommandIdempotency idempotency;

    public CancelDeliveryHandler(
            DeliveryEventStore eventStore,
            CommandIdempotency idempotency
    ) {
        this.eventStore = eventStore;
        this.idempotency = idempotency;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CommandResult handle(CancelDelivery command) {

        Objects.requireNonNull(command, "command");

        String requestHash =
                CommandFingerprint.forCancel(command);

        CommandReceipt receipt = new CommandReceipt(
                command.actorId(),
                command.commandId(),
                COMMAND_TYPE,
                requestHash,
                command.deliveryId(),
                Math.incrementExact(command.expectedVersion())
        );

        Optional<CommandResult> replay =
                idempotency.reserveOrReplay(receipt);

        if (replay.isPresent()) {

            return replay.get();
        }

        Delivery delivery = eventStore.load(
                command.deliveryId()
        ).orElseThrow(
                () -> new DeliveryNotFoundException(
                        command.deliveryId()
                )
        );

        DeliveryCancelled event = delivery.cancel(
                command,
                UUID.randomUUID(),
                Instant.now()
        );

        eventStore.append(event);

        Delivery cancelled = delivery.apply(event);

        return new CommandResult(
                cancelled,
                Optional.of(event)
        );
    }
}