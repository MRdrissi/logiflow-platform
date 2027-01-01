package com.logiflow.delivery.dto;

import com.logiflow.delivery.application.code.CodeStatus;
import com.logiflow.delivery.domain.model.enums.DeliveryStatus;
import com.logiflow.delivery.domain.model.valueobjects.Parcel;
import com.logiflow.delivery.domain.model.valueobjects.location.DeliveryPoint;

import java.time.Instant;
import java.util.UUID;

// The pickup as the assigned driver sees it, from the assignment. The arrival is null before
// it, and the code too. The parcel is the one declared by the client, to compare with the real
// one. Once the parcel is collected, the contact, the instructions and the code are null.
public record PickupView(UUID deliveryId, String reference, DeliveryStatus status,
                         Instant arrivedAt, Instant collectedAt, Parcel parcel,
                         DeliveryPoint.Contact contact, String instructions, CodeStatus code) {
}
