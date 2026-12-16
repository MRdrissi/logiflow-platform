package com.logiflow.delivery.application.idempotency;

import com.logiflow.delivery.domain.command.CreateDelivery;
import com.logiflow.delivery.domain.model.DeliveryPoint;
import com.logiflow.delivery.domain.model.Parcel;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static com.logiflow.delivery.DeliveryFixtures.*;
import static org.junit.jupiter.api.Assertions.*;

class CommandFingerprintTest {

    private String fingerprint(DeliveryPoint pickup, DeliveryPoint destination, Parcel parcel) {
        return CommandFingerprint.forCreate(new CreateDelivery(
                UUID.randomUUID(), "client", pickup, destination, parcel));
    }

    @Test
    void distinguishesStopDetailsAndParcelCharacteristics() {
        String original = fingerprint(PICKUP, DESTINATION, PARCEL);
        assertEquals(original, fingerprint(PICKUP, DESTINATION, parcel("0.5")));
        assertNotEquals(original, fingerprint(new DeliveryPoint(
                DESTINATION.contact(), PICKUP.address(), PICKUP.timeWindow(), PICKUP.instructions()),
                DESTINATION, PARCEL));
        assertNotEquals(original, fingerprint(PICKUP, new DeliveryPoint(
                DESTINATION.contact(), DESTINATION.address(), DESTINATION.timeWindow(), "Call"), PARCEL));
        assertNotEquals(original, fingerprint(PICKUP, DESTINATION, new Parcel(
                PARCEL.category(), PARCEL.description(), true, PARCEL.weightKg(),
                PARCEL.lengthCm(), PARCEL.widthCm(), PARCEL.heightCm())));
    }
}
