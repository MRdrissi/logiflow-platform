package com.logiflow.delivery.application.idempotency.receipt;

import java.util.Optional;
import java.util.UUID;

public interface CommandReceiptStore {

    boolean tryReserve(CommandReceipt receipt);

    Optional<CommandReceipt> find(
            String actorId,
            UUID commandId
    );
}