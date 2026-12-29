package com.logiflow.delivery.dto;

import com.logiflow.delivery.application.code.CodeStatus;
import com.logiflow.delivery.domain.model.enums.DeliveryStatus;
import com.logiflow.delivery.domain.model.valueobjects.Parcel;

import java.time.Instant;
import java.util.UUID;

// The pickup as the assigned driver sees it. The arrival is null before it, and the code
// too. The code is null again once the parcel is collected.
// The parcel is the one declared by the client, to compare with the real one.
public record PickupView(UUID deliveryId, String reference, DeliveryStatus status,
                         Instant arrivedAt, Instant collectedAt, Parcel parcel, CodeStatus code) {
}
