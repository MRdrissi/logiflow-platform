package com.logiflow.delivery.application.idempotency;

import com.logiflow.delivery.application.command.CommandResult;
import com.logiflow.delivery.application.idempotency.receipt.CommandReceipt;
import com.logiflow.delivery.application.idempotency.receipt.CommandReceiptStore;
import com.logiflow.delivery.domain.model.entities.Delivery;
import com.logiflow.delivery.domain.repository.DeliveryEventStore;

import org.springframework.stereotype.Component;

import java.util.Optional;

@Component
public class CommandIdempotency {

    private final CommandReceiptStore receiptStore;
    private final DeliveryEventStore eventStore;

    public CommandIdempotency(
            CommandReceiptStore receiptStore,
            DeliveryEventStore eventStore
    ) {
        this.receiptStore = receiptStore;
        this.eventStore = eventStore;
    }

    public Optional<CommandResult> reserveOrReplay(
            CommandReceipt proposed
    ) {

        if (receiptStore.tryReserve(proposed)) {

            return Optional.empty();
        }

        CommandReceipt existing = receiptStore.find(
                proposed.actorId(),
                proposed.commandId()
        ).orElseThrow(() -> new IllegalStateException(
                "Existing command receipt not found"
        ));

        if (!existing.commandType()
                .equals(proposed.commandType())
                || !existing.requestHash()
                .equals(proposed.requestHash())) {

            throw new IdempotencyConflictException();
        }

        Delivery originalResult = eventStore.loadAtVersion(
                existing.deliveryId(),
                existing.resultVersion()
        ).orElseThrow(() -> new IllegalStateException(
                "Original command result not found"
        ));

        return Optional.of(
                new CommandResult(
                        originalResult,
                        Optional.empty()
                )
        );
    }
}