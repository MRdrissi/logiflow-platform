package com.logiflow.delivery.application.command;

import com.logiflow.delivery.application.idempotency.CommandFingerprint;
import com.logiflow.delivery.application.idempotency.CommandIdempotency;
import com.logiflow.delivery.application.idempotency.CommandReceipt;
import com.logiflow.delivery.domain.command.CreateDelivery;
import com.logiflow.delivery.domain.event.DeliveryCreated;
import com.logiflow.delivery.domain.model.entities.Delivery;
import com.logiflow.delivery.domain.repository.DeliveryEventStore;
import com.logiflow.delivery.domain.repository.DeliveryReferenceGenerator;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Service
public class CreateDeliveryHandler {

    private static final String COMMAND_TYPE =
            "CreateDelivery";

    private final DeliveryEventStore eventStore;
    private final CommandIdempotency idempotency;
    private final DeliveryReferenceGenerator referenceGenerator;

    public CreateDeliveryHandler(
            DeliveryEventStore eventStore,
            CommandIdempotency idempotency,
            DeliveryReferenceGenerator referenceGenerator
    ) {
        this.eventStore = eventStore;
        this.idempotency = idempotency;
        this.referenceGenerator = referenceGenerator;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CommandResult handle(CreateDelivery command) {

        Objects.requireNonNull(command, "command");

        UUID deliveryId = UUID.randomUUID();

        String requestHash =
                CommandFingerprint.forCreate(command);

        CommandReceipt receipt = new CommandReceipt(
                command.actorId(),
                command.commandId(),
                COMMAND_TYPE,
                requestHash,
                deliveryId,
                1
        );

        Optional<CommandResult> replay =
                idempotency.reserveOrReplay(receipt);

        if (replay.isPresent()) {

            return replay.get();
        }

        // Generated only for a fresh command: a retry keeps the original reference.
        Instant occurredAt = Instant.now();

        DeliveryCreated event = Delivery.create(
                command,
                deliveryId,
                referenceGenerator.nextReference(occurredAt),
                UUID.randomUUID(),
                occurredAt
        );

        eventStore.append(event);

        Delivery delivery = Delivery.from(event);

        return new CommandResult(
                delivery,
                Optional.of(event)
        );
    }
}