package com.logiflow.delivery.application.idempotency;

import java.util.Optional;
import java.util.UUID;

public interface CommandReceiptStore {

    boolean tryReserve(CommandReceipt receipt);

    Optional<CommandReceipt> find(
            String actorId,
            UUID commandId
    );
}