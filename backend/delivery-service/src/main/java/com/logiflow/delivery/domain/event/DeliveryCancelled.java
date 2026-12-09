package com.logiflow.delivery.domain.event;

import java.util.Objects;

public record DeliveryCancelled(
        EventMetadata metadata
) implements DeliveryEvent {

    public static final String TYPE = "DeliveryCancelled";

    public DeliveryCancelled {
        Objects.requireNonNull(metadata, "metadata");
    }

    @Override
    public String eventType() {
        return TYPE;
    }
}