package com.logiflow.driver.domain.model.transfer;

import com.logiflow.driver.domain.model.mission.Mission;

import java.time.Instant;
import java.util.UUID;

// A parcel that must go from one driver to another, as one of them sees it. The fields are
// exactly the Transfer body of the Driver Service contract, section 3.
public record Transfer(
        UUID deliveryId,
        String deliveryReference,
        String incidentReference,
        Role role,
        Status status,
        // The driver who holds the parcel and stays in charge of it.
        Party from,
        // Null, like the meeting point, until the system finds a driver.
        Party to,
        Mission.Address meetingPoint,
        Mission.Parcel parcel,
        Instant openedAt,
        // The sender stays in charge between the two confirmations.
        Instant handedOverAt,
        Instant receivedAt,
        // Null until the delivery service has recorded the resumption.
        Instant resumedAt
) {

    // The parcel was received, but the delivery is still interrupted.
    public boolean awaitsResumption() {
        return receivedAt != null && resumedAt == null;
    }

    public enum Role {
        SENDER,
        RECEIVER
    }

    public enum Status {
        AWAITING_DRIVER,
        AWAITING_HANDOVER,
        AWAITING_RECEIPT,
        COMPLETED
    }

    public record Party(String firstName, String lastName, String routeReference) {
    }
}
