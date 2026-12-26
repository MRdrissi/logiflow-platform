package com.logiflow.delivery.application.idempotency.receipt;

import java.util.UUID;

public record CommandReceipt(
        String actorId,
        UUID commandId,
        String commandType,
        String requestHash,
        UUID deliveryId,
        int resultVersion
) {
}