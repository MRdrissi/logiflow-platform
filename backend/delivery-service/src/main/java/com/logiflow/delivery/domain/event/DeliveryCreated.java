package com.logiflow.delivery.domain.event;

import com.logiflow.delivery.domain.event.metadata.EventMetadata;
import com.logiflow.delivery.domain.model.valueobjects.Money;
import com.logiflow.delivery.domain.model.valueobjects.Parcel;
import com.logiflow.delivery.domain.model.valueobjects.location.DeliveryPoint;

import java.util.Objects;
import java.util.UUID;

public record DeliveryCreated(
        EventMetadata metadata,
        String clientId,
        String reference,
        DeliveryPoint pickup,
        DeliveryPoint destination,
        Parcel parcel,
        UUID quoteId,
        Money price
) implements DeliveryEvent {

    public static final String TYPE = "DeliveryCreated";

    public DeliveryCreated {

        Objects.requireNonNull(metadata, "metadata");
        Objects.requireNonNull(pickup, "pickup");
        Objects.requireNonNull(destination, "destination");
        Objects.requireNonNull(parcel, "parcel");
        Objects.requireNonNull(quoteId, "quoteId");
        Objects.requireNonNull(price, "price");

        if (clientId == null || clientId.isBlank()) {
            throw new IllegalArgumentException(
                    "Client ID is required"
            );
        }

        if (reference == null || reference.isBlank()) {
            throw new IllegalArgumentException(
                    "Reference is required"
            );
        }
    }

    @Override
    public String eventType() {
        return TYPE;
    }
}
