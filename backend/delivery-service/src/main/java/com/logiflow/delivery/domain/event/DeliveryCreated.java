package com.logiflow.delivery.domain.event;

import com.logiflow.delivery.domain.model.DeliveryPoint;
import com.logiflow.delivery.domain.model.Parcel;

import java.util.Objects;

public record DeliveryCreated(
        EventMetadata metadata,
        String clientId,
        DeliveryPoint pickup,
        DeliveryPoint destination,
        Parcel parcel
) implements DeliveryEvent {

    public static final String TYPE = "DeliveryCreated";

    public DeliveryCreated {

        Objects.requireNonNull(metadata, "metadata");
        Objects.requireNonNull(pickup, "pickup");
        Objects.requireNonNull(destination, "destination");
        Objects.requireNonNull(parcel, "parcel");

        if (clientId == null || clientId.isBlank()) {
            throw new IllegalArgumentException(
                    "Client ID is required"
            );
        }
    }

    @Override
    public String eventType() {
        return TYPE;
    }
}
