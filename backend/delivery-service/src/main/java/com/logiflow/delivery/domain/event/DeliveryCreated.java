package com.logiflow.delivery.domain.event;

import com.logiflow.delivery.domain.model.Address;
import com.logiflow.delivery.domain.model.Parcel;

import java.util.Objects;

public record DeliveryCreated(
        EventMetadata metadata,
        String clientId,
        Address pickupAddress,
        Address destinationAddress,
        Parcel parcel,
        String instructions
) implements DeliveryEvent {

    public static final String TYPE = "DeliveryCreated";

    public DeliveryCreated {

        Objects.requireNonNull(metadata, "metadata");
        Objects.requireNonNull(pickupAddress, "pickupAddress");
        Objects.requireNonNull(destinationAddress, "destinationAddress");
        Objects.requireNonNull(parcel, "parcel");

        if (clientId == null || clientId.isBlank()) {
            throw new IllegalArgumentException(
                    "Client ID is required"
            );
        }

        if (instructions != null && instructions.length() > 500) {
            throw new IllegalArgumentException(
                    "Instructions exceed 500 characters"
            );
        }
    }

    @Override
    public String eventType() {
        return TYPE;
    }
}