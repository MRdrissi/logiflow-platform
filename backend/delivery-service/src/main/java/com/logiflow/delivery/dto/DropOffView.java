package com.logiflow.delivery.dto;

import com.logiflow.delivery.application.code.CodeStatus;
import com.logiflow.delivery.domain.model.enums.DeliveryStatus;
import com.logiflow.delivery.domain.model.valueobjects.Parcel;
import com.logiflow.delivery.domain.model.valueobjects.location.DeliveryPoint;

import java.time.Instant;
import java.util.UUID;

// The drop-off as the driver who has the parcel sees it. The times and the code are null
// before their step. The code is null again once used. The contact and the instructions are those
// of the recipient, until the handover.
public record DropOffView(UUID deliveryId, String reference, DeliveryStatus status,
                          Instant startedAt, Instant arrivedAt, Instant verifiedAt,
                          Instant deliveredAt, Parcel parcel, DeliveryPoint.Contact contact,
                          String instructions, CodeStatus code) {
}
