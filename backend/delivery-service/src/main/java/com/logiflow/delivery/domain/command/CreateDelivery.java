package com.logiflow.delivery.domain.command;

import com.logiflow.delivery.domain.model.valueobjects.DeliveryPoint;
import com.logiflow.delivery.domain.model.valueobjects.Money;
import com.logiflow.delivery.domain.model.valueobjects.Parcel;

import java.util.Objects;
import java.util.UUID;

public record CreateDelivery(
        UUID commandId,
        String actorId,
        UUID quoteId,
        DeliveryPoint pickup,
        DeliveryPoint destination,
        Parcel parcel,
        Money price
) {

    public CreateDelivery {

        Objects.requireNonNull(commandId, "commandId");
        Objects.requireNonNull(quoteId, "quoteId");
        Objects.requireNonNull(pickup, "pickup");
        Objects.requireNonNull(destination, "destination");
        Objects.requireNonNull(parcel, "parcel");
        Objects.requireNonNull(price, "price");

        if (actorId == null || actorId.isBlank()) {
            throw new IllegalArgumentException(
                    "Actor ID is required"
            );
        }
    }
}
