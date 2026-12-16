package com.logiflow.delivery.infrastructure.persistence;

import com.logiflow.delivery.domain.event.DeliveryCancelled;
import com.logiflow.delivery.domain.event.DeliveryCreated;
import com.logiflow.delivery.domain.event.DeliveryEvent;
import com.logiflow.delivery.domain.event.EventMetadata;
import com.logiflow.delivery.domain.model.DeliveryPoint;
import com.logiflow.delivery.domain.model.Money;
import com.logiflow.delivery.domain.model.Parcel;

import org.springframework.stereotype.Component;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.Objects;
import java.util.UUID;

@Component
public class DeliveryEventSerializer {

    private final JsonMapper jsonMapper =
            JsonMapper.builder().build();

    public String serialize(DeliveryEvent event) {

        Objects.requireNonNull(event, "event");

        if (event instanceof DeliveryCreated created) {

            DeliveryCreatedPayload payload =
                    new DeliveryCreatedPayload(
                            created.clientId(),
                            created.reference(),
                            created.pickup(),
                            created.destination(),
                            created.parcel(),
                            created.quoteId(),
                            created.price()
                    );

            return jsonMapper.writeValueAsString(payload);
        }

        if (event instanceof DeliveryCancelled) {
            return "{}";
        }

        throw new IllegalArgumentException(
                "Unsupported event type: " + event.eventType()
        );
    }

    public DeliveryEvent deserialize(
            String eventType,
            EventMetadata metadata,
            String payload
    ) {

        Objects.requireNonNull(eventType, "eventType");
        Objects.requireNonNull(metadata, "metadata");
        Objects.requireNonNull(payload, "payload");

        return switch (eventType) {

            case DeliveryCreated.TYPE ->
                    deserializeCreated(metadata, payload);

            case DeliveryCancelled.TYPE ->
                    deserializeCancelled(metadata, payload);

            default -> throw new IllegalArgumentException(
                    "Unsupported event type: " + eventType
            );
        };
    }

    private DeliveryCreated deserializeCreated(
            EventMetadata metadata,
            String payload
    ) {

        DeliveryCreatedPayload data = jsonMapper.readValue(
                payload,
                DeliveryCreatedPayload.class
        );

        if (data == null) {
            throw new IllegalArgumentException(
                    "Creation payload cannot be null"
            );
        }

        return new DeliveryCreated(
                metadata,
                data.clientId(),
                data.reference(),
                data.pickup(),
                data.destination(),
                data.parcel(),
                data.quoteId(),
                data.price()
        );
    }

    private DeliveryCancelled deserializeCancelled(
            EventMetadata metadata,
            String payload
    ) {

        JsonNode data = jsonMapper.readTree(payload);

        if (data == null || !data.isObject() || !data.isEmpty()) {
            throw new IllegalArgumentException(
                    "Cancellation payload must be an empty JSON object"
            );
        }

        return new DeliveryCancelled(metadata);
    }

    private record DeliveryCreatedPayload(
            String clientId,
            String reference,
            DeliveryPoint pickup,
            DeliveryPoint destination,
            Parcel parcel,
            UUID quoteId,
            Money price
    ) {
    }
}
