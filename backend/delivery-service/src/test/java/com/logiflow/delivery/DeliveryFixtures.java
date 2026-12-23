package com.logiflow.delivery;

import com.logiflow.delivery.domain.command.CreateDelivery;
import com.logiflow.delivery.domain.model.enums.CancellationReason;
import com.logiflow.delivery.domain.model.valueobjects.Address;
import com.logiflow.delivery.domain.model.valueobjects.CancellationDetails;
import com.logiflow.delivery.domain.model.valueobjects.DeliveryPoint;
import com.logiflow.delivery.domain.model.valueobjects.DeliveryPoint.Contact;
import com.logiflow.delivery.domain.model.valueobjects.DeliveryPoint.TimeWindow;
import com.logiflow.delivery.domain.model.valueobjects.Money;
import com.logiflow.delivery.domain.model.valueobjects.Parcel;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public final class DeliveryFixtures {

    private DeliveryFixtures() {
    }

    public static final DeliveryPoint PICKUP = new DeliveryPoint(
            new Contact("Amal Test", "+212600000001"),
            new Address("Avenue Mohammed V", "Rabat", "10000", "MA",
                    new BigDecimal("34.016"), new BigDecimal("-6.835")),
            new TimeWindow(Instant.parse("2027-01-11T09:45:00Z"),
                    Instant.parse("2027-01-11T10:15:00Z")),
            "Call before arrival"
    );

    public static final DeliveryPoint DESTINATION = new DeliveryPoint(
            new Contact("Sami Test", "0600000002"),
            new Address("Avenue Hassan II", "Sale", null, "MA",
                    new BigDecimal("34.038"), new BigDecimal("-6.807")),
            new TimeWindow(Instant.parse("2027-01-11T10:45:00Z"),
                    Instant.parse("2027-01-11T11:15:00Z")),
            null
    );

    public static final Parcel PARCEL = parcel("0.500");

    public static final UUID QUOTE_ID =
            UUID.fromString("09cb28f9-56af-4847-9286-21450964b61a");

    public static final Money PRICE = Money.mad(new BigDecimal("35"));

    public static final String REFERENCE = "LF-20270110-0042";

    public static final CancellationDetails CANCELLATION = new CancellationDetails(
            CancellationReason.OTHER, "The recipient is unavailable.");

    public static CreateDelivery createCommand(
            UUID commandId, String actorId,
            DeliveryPoint pickup, DeliveryPoint destination, Parcel parcel
    ) {
        return new CreateDelivery(commandId, actorId, QUOTE_ID,
                pickup, destination, parcel, PRICE);
    }

    public static Parcel parcel(String weight) {
        return new Parcel("DOCUMENTS", "Documents", false, new BigDecimal(weight),
                BigDecimal.valueOf(32), BigDecimal.valueOf(24), BigDecimal.valueOf(2));
    }
}
