package com.logiflow.delivery.domain.command;

import com.logiflow.delivery.domain.model.Address;
import com.logiflow.delivery.domain.model.Parcel;

import java.util.Objects;
import java.util.UUID;

public record CreateDelivery(
        UUID commandId,
        String actorId,
        Address pickupAddress,
        Address destinationAddress,
        Parcel parcel,
        String instructions
) {

    public CreateDelivery {

        Objects.requireNonNull(commandId, "commandId");
        Objects.requireNonNull(pickupAddress, "pickupAddress");
        Objects.requireNonNull(destinationAddress, "destinationAddress");
        Objects.requireNonNull(parcel, "parcel");

        if (actorId == null || actorId.isBlank()) {
            throw new IllegalArgumentException(
                    "Actor ID is required"
            );
        }

        if (instructions != null && instructions.length() > 500) {
            throw new IllegalArgumentException(
                    "Instructions exceed 500 characters"
            );
        }
    }
}