package com.logiflow.delivery.dto;

import com.logiflow.delivery.application.code.CodeStatus;
import com.logiflow.delivery.domain.model.enums.DeliveryStatus;
import com.logiflow.delivery.domain.model.valueobjects.Parcel;

import java.time.Instant;
import java.util.UUID;

// The pickup as the assigned driver sees it. The arrival and the code are null before the
// arrival. The parcel is the one declared by the client, to compare with the real one.
public record PickupView(UUID deliveryId, String reference, DeliveryStatus status,
                         Instant arrivedAt, Parcel parcel, CodeStatus code) {
}
