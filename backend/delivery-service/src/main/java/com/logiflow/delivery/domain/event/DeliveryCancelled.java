package com.logiflow.delivery.domain.event;

import com.logiflow.delivery.domain.event.metadata.EventMetadata;
import com.logiflow.delivery.domain.model.valueobjects.CancellationDetails;

import java.util.Objects;

public record DeliveryCancelled(
        EventMetadata metadata,
        CancellationDetails cancellation
) implements DeliveryEvent {

    public static final String TYPE = "DeliveryCancelled";

    public DeliveryCancelled {
        Objects.requireNonNull(metadata, "metadata");
        Objects.requireNonNull(cancellation, "cancellation");
    }

    @Override
    public String eventType() {
        return TYPE;
    }
}