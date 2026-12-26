package com.logiflow.delivery;

import com.logiflow.delivery.application.idempotency.CommandFingerprint;
import com.logiflow.delivery.domain.command.CreateDelivery;
import com.logiflow.delivery.domain.model.entities.DeliveryQuote;
import com.logiflow.delivery.domain.model.enums.CancellationReason;
import com.logiflow.delivery.domain.model.valueobjects.CancellationDetails;
import com.logiflow.delivery.domain.model.valueobjects.Money;
import com.logiflow.delivery.domain.model.valueobjects.Parcel;
import com.logiflow.delivery.domain.model.valueobjects.location.Address;
import com.logiflow.delivery.domain.model.valueobjects.location.DeliveryPoint;
import com.logiflow.delivery.domain.model.valueobjects.location.DeliveryPoint.Contact;
import com.logiflow.delivery.domain.model.valueobjects.location.DeliveryPoint.TimeWindow;
import com.logiflow.delivery.domain.repository.DeliveryQuoteStore;
import com.logiflow.delivery.domain.service.DeliveryPricing;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public final class DeliveryFixtures {

    private DeliveryFixtures() {
    }

    // Far in the future: the real clock refuses a pickup in the past.
    public static final DeliveryPoint PICKUP = new DeliveryPoint(
            new Contact("Amal Test", "+212600000001"),
            new Address("Avenue Mohammed V", "Rabat", "10000", "MA",
                    new BigDecimal("34.016"), new BigDecimal("-6.835")),
            new TimeWindow(Instant.parse("2099-01-11T09:45:00Z"),
                    Instant.parse("2099-01-11T10:15:00Z")),
            "Call before arrival"
    );

    public static final DeliveryPoint DESTINATION = new DeliveryPoint(
            new Contact("Sami Test", "0600000002"),
            new Address("Avenue Hassan II", "Sale", null, "MA",
                    new BigDecimal("34.038"), new BigDecimal("-6.807")),
            new TimeWindow(Instant.parse("2099-01-11T10:45:00Z"),
                    Instant.parse("2099-01-11T11:15:00Z")),
            null
    );

    public static final Parcel PARCEL = parcel("0.500");

    public static final UUID QUOTE_ID =
            UUID.fromString("09cb28f9-56af-4847-9286-21450964b61a");

    public static final Money PRICE = Money.mad(new BigDecimal("35"));

    public static final String REFERENCE = "LF-20270110-0042";

    public static final CancellationDetails CANCELLATION = new CancellationDetails(
            CancellationReason.OTHER, "The recipient is unavailable.");

    // The JSON body for PICKUP, DESTINATION and PARCEL.
    public static final String QUOTE_REQUEST = """
            {
              "pickup": {
                "contact": {"fullName": "Amal Test", "phoneNumber": "+212600000001"},
                "address": {"street": "Avenue Mohammed V", "city": "Rabat",
                            "postalCode": "10000", "countryCode": "MA",
                            "latitude": 34.016, "longitude": -6.835},
                "timeWindow": {"startAt": "2099-01-11T09:45:00Z",
                               "endAt": "2099-01-11T10:15:00Z"},
                "instructions": "Call before arrival"
              },
              "destination": {
                "contact": {"fullName": "Sami Test", "phoneNumber": "0600000002"},
                "address": {"street": "Avenue Hassan II", "city": "Sale",
                            "countryCode": "MA",
                            "latitude": 34.038, "longitude": -6.807},
                "timeWindow": {"startAt": "2099-01-11T10:45:00Z",
                               "endAt": "2099-01-11T11:15:00Z"}
              },
              "parcel": {
                "category": "DOCUMENTS", "description": "Documents", "fragile": false,
                "weightKg": 0.5, "lengthCm": 32, "widthCm": 24, "heightCm": 2
              }
            }
            """;

    public static CreateDelivery createCommand(
            UUID commandId, String actorId,
            DeliveryPoint pickup, DeliveryPoint destination, Parcel parcel
    ) {
        return new CreateDelivery(commandId, actorId, QUOTE_ID,
                pickup, destination, parcel);
    }

    // 6.4 km gives 35 MAD for the default parcel.
    public static DeliveryQuote quoteFor(CreateDelivery command, Instant createdAt) {
        BigDecimal distanceKm = new BigDecimal("6.4");

        return new DeliveryQuote(
                command.quoteId(), command.actorId(),
                CommandFingerprint.forOrder(
                        command.pickup(), command.destination(), command.parcel()),
                distanceKm, 24, DeliveryPricing.calculate(distanceKm, command.parcel()),
                createdAt, null);
    }

    // Stores a fresh quote for the order and returns the command that confirms it.
    public static CreateDelivery withQuote(DeliveryQuoteStore quotes, CreateDelivery command) {
        CreateDelivery confirmed = new CreateDelivery(
                command.commandId(), command.actorId(), UUID.randomUUID(),
                command.pickup(), command.destination(), command.parcel());

        quotes.save(quoteFor(confirmed, Instant.now()));

        return confirmed;
    }

    public static Parcel parcel(String weight) {
        return new Parcel("DOCUMENTS", "Documents", false, new BigDecimal(weight),
                BigDecimal.valueOf(32), BigDecimal.valueOf(24), BigDecimal.valueOf(2));
    }
}
