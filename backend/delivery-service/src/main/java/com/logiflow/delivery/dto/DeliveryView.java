package com.logiflow.delivery.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.logiflow.delivery.domain.model.entities.Delivery;
import com.logiflow.delivery.domain.model.enums.DeliveryAction;
import com.logiflow.delivery.domain.model.enums.DeliveryAlert;
import com.logiflow.delivery.domain.model.enums.DeliveryStatus;
import com.logiflow.delivery.domain.model.valueobjects.CancellationDetails;
import com.logiflow.delivery.domain.model.valueobjects.DeliveryAssignment;
import com.logiflow.delivery.domain.model.valueobjects.Money;
import com.logiflow.delivery.domain.model.valueobjects.Parcel;
import com.logiflow.delivery.domain.model.valueobjects.location.DeliveryPoint;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

// Same representation for reads and original command results, including retries.
public record DeliveryView(
        UUID id, String reference, String clientId,
        DeliveryPoint pickup, DeliveryPoint destination, Parcel parcel,
        Money price, DeliveryStatus status, CancellationDetails cancellation,
        int version, Instant createdAt, Instant updatedAt,
        @JsonInclude(JsonInclude.Include.NON_NULL) DeliveryAssignment assignment,
        // Detail, and list of an administrator. Absent until the first event of the driver is received.
        @JsonInclude(JsonInclude.Include.NON_NULL) AssignedDriver driver,
        // Only during the execution, when something needs attention.
        @JsonInclude(JsonInclude.Include.NON_NULL) DeliveryAlert alert,
        // Full minutes after the agreed window, only with the alert DELAYED.
        @JsonInclude(JsonInclude.Include.NON_NULL) Integer delayMinutes,
        List<DeliveryAction> allowedActions
) {
    // The result of a command of the owner: created or cancelled, so without an alert.
    public static DeliveryView from(Delivery delivery) {
        return new DeliveryView(delivery.id(), delivery.reference(), delivery.clientId(),
                delivery.pickup(), delivery.destination(), delivery.parcel(),
                delivery.price(), delivery.status(), delivery.cancellation(),
                delivery.version(), delivery.createdAt(), delivery.updatedAt(), delivery.assignment(),
                null, null, null,
                DeliveryAction.ofOwner(delivery.status(), false));
    }
}
