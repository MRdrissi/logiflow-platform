package com.logiflow.delivery.application.idempotency;

import com.logiflow.delivery.domain.command.CancelDelivery;
import com.logiflow.delivery.domain.command.CreateDelivery;
import com.logiflow.delivery.domain.model.enums.CancellationReason;
import com.logiflow.delivery.domain.model.valueobjects.CancellationDetails;
import com.logiflow.delivery.domain.model.valueobjects.DeliveryPoint;
import com.logiflow.delivery.domain.model.valueobjects.Money;
import com.logiflow.delivery.domain.model.valueobjects.Parcel;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.UUID;

import static com.logiflow.delivery.DeliveryFixtures.*;
import static org.junit.jupiter.api.Assertions.*;

class CommandFingerprintTest {

    private String fingerprint(DeliveryPoint pickup, DeliveryPoint destination, Parcel parcel) {
        return CommandFingerprint.forCreate(createCommand(
                UUID.randomUUID(), "client", pickup, destination, parcel));
    }

    private static final UUID DELIVERY_ID = UUID.randomUUID();

    private String cancelFingerprint(CancellationReason reason, String comment) {
        return CommandFingerprint.forCancel(new CancelDelivery(UUID.randomUUID(), DELIVERY_ID,
                "client", 1, new CancellationDetails(reason, comment)));
    }

    @Test
    void distinguishesCancellationReasonAndComment() {
        String original = cancelFingerprint(CancellationReason.OTHER, "The recipient is unavailable.");
        assertEquals(original, cancelFingerprint(CancellationReason.OTHER, "The recipient is unavailable."));
        assertNotEquals(original, cancelFingerprint(CancellationReason.OTHER, "Another comment"));
        assertNotEquals(original, cancelFingerprint(
                CancellationReason.CHANGE_OF_PLANS, "The recipient is unavailable."));
        assertEquals(cancelFingerprint(CancellationReason.CHANGE_OF_PLANS, null),
                cancelFingerprint(CancellationReason.CHANGE_OF_PLANS, " "));
        assertEquals(original, cancelFingerprint(CancellationReason.OTHER, "  The recipient is unavailable. \n"));
    }

    @Test
    void includesQuoteIdButNotServerDerivedPrice() {
        String original = fingerprint(PICKUP, DESTINATION, PARCEL);
        assertNotEquals(original, CommandFingerprint.forCreate(new CreateDelivery(
                UUID.randomUUID(), "client", UUID.randomUUID(), PICKUP, DESTINATION, PARCEL, PRICE)));
        assertEquals(original, CommandFingerprint.forCreate(new CreateDelivery(
                UUID.randomUUID(), "client", QUOTE_ID, PICKUP, DESTINATION, PARCEL,
                Money.mad(new BigDecimal("40")))));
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
