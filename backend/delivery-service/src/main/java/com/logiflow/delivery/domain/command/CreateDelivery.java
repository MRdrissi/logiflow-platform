package com.logiflow.delivery.domain.command;

import com.logiflow.delivery.domain.model.DeliveryPoint;
import com.logiflow.delivery.domain.model.Parcel;

import java.util.Objects;
import java.util.UUID;

public record CreateDelivery(
        UUID commandId,
        String actorId,
        DeliveryPoint pickup,
        DeliveryPoint destination,
        Parcel parcel
) {

    public CreateDelivery {

        Objects.requireNonNull(commandId, "commandId");
        Objects.requireNonNull(pickup, "pickup");
        Objects.requireNonNull(destination, "destination");
        Objects.requireNonNull(parcel, "parcel");

        if (actorId == null || actorId.isBlank()) {
            throw new IllegalArgumentException(
                    "Actor ID is required"
            );
        }
    }
}
