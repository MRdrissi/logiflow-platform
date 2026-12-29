package com.logiflow.delivery.dto;

import com.logiflow.delivery.application.code.CodeStatus;
import com.logiflow.delivery.domain.model.enums.DeliveryStatus;
import com.logiflow.delivery.domain.model.valueobjects.Parcel;

import java.time.Instant;
import java.util.UUID;

// The drop-off as the driver who has the parcel sees it. The start, the arrival and the
// code are null before their step.
public record DropOffView(UUID deliveryId, String reference, DeliveryStatus status,
                          Instant startedAt, Instant arrivedAt, Parcel parcel, CodeStatus code) {
}
