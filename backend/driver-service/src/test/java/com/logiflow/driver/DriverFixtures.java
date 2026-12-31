package com.logiflow.driver;

import com.logiflow.driver.domain.command.CreateDriver;
import com.logiflow.driver.domain.command.UpdateDriver;
import com.logiflow.driver.domain.model.Depot;
import com.logiflow.driver.domain.model.Driver;
import com.logiflow.driver.domain.model.Vehicle;
import com.logiflow.driver.domain.model.enums.AccountStatus;
import com.logiflow.driver.domain.model.enums.Availability;
import com.logiflow.driver.domain.model.enums.VehicleType;
import com.logiflow.driver.domain.model.mission.Mission;
import com.logiflow.driver.domain.model.mission.MissionStatus;
import com.logiflow.driver.domain.model.route.Route;
import com.logiflow.driver.domain.model.route.RouteStop;
import com.logiflow.driver.domain.model.route.StopType;
import com.logiflow.driver.domain.model.transfer.Transfer;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

// Data of the contract examples.
public final class DriverFixtures {

    public static final Instant NOW = Instant.parse("2027-01-10T12:00:00Z");

    public static final UUID DRIVER_ID =
            UUID.fromString("5d0c4f0e-3f0b-4a53-9d0e-0b8f5a4c7e21");

    public static final Depot RABAT = new Depot("RABAT", "Rabat depot", "Rabat",
            new BigDecimal("34.0209"), new BigDecimal("-6.8416"));

    public static final Driver.Identity IDENTITY = new Driver.Identity(
            "Youssef", "Test", "youssef.test@example.com", "+212600000003");

    public static final Vehicle VEHICLE =
            new Vehicle(VehicleType.CAR, "Renault", "Kangoo", "41235-A-1");

    public static final CreateDriver COMMAND =
            new CreateDriver(IDENTITY, "RABAT", VEHICLE);

    public static final String REQUEST = """
            {
              "firstName": "Youssef",
              "lastName": "Test",
              "email": "youssef.test@example.com",
              "phoneNumber": "+212600000003",
              "depotCode": "RABAT",
              "vehicle": {
                "type": "CAR",
                "brand": "Renault",
                "model": "Kangoo",
                "registrationNumber": "41235-A-1"
              }
            }
            """;

    public static final Mission MISSION = new Mission(
            UUID.fromString("a18a512b-7f91-44ac-8f07-c5e29e2db311"),
            "LF-20270110-0042",
            MissionStatus.ASSIGNED,
            new Mission.Route("RT-038", LocalDate.of(2027, 1, 11)),
            new Mission.Stop(
                    new Mission.Address("Avenue Mohammed V", "Rabat", "10000", "MA",
                            new BigDecimal("34.016"), new BigDecimal("-6.835")),
                    new Mission.TimeWindow(
                            Instant.parse("2027-01-11T09:45:00Z"),
                            Instant.parse("2027-01-11T10:15:00Z"))),
            new Mission.Stop(
                    new Mission.Address("Avenue Hassan II", "Salé", null, "MA",
                            new BigDecimal("34.038"), new BigDecimal("-6.807")),
                    new Mission.TimeWindow(
                            Instant.parse("2027-01-11T10:45:00Z"),
                            Instant.parse("2027-01-11T11:15:00Z"))),
            new Mission.Parcel("DOCUMENTS", new BigDecimal("0.5"), false),
            Instant.parse("2027-01-10T12:01:00Z"), null, null, null, null, null, null, null,
            null, null, null, null, null, null, 0, null);

    public static final String MISSION_BODY = """
            {
              "deliveryId": "a18a512b-7f91-44ac-8f07-c5e29e2db311",
              "reference": "LF-20270110-0042",
              "status": "ASSIGNED",
              "route": {
                "reference": "RT-038",
                "date": "2027-01-11"
              },
              "pickup": {
                "address": {
                  "street": "Avenue Mohammed V",
                  "city": "Rabat",
                  "postalCode": "10000",
                  "countryCode": "MA",
                  "latitude": 34.016,
                  "longitude": -6.835
                },
                "timeWindow": {
                  "startAt": "2027-01-11T09:45:00Z",
                  "endAt": "2027-01-11T10:15:00Z"
                }
              },
              "destination": {
                "address": {
                  "street": "Avenue Hassan II",
                  "city": "Salé",
                  "postalCode": null,
                  "countryCode": "MA",
                  "latitude": 34.038,
                  "longitude": -6.807
                },
                "timeWindow": {
                  "startAt": "2027-01-11T10:45:00Z",
                  "endAt": "2027-01-11T11:15:00Z"
                }
              },
              "parcel": {
                "category": "DOCUMENTS",
                "weightKg": 0.5,
                "fragile": false
              },
              "assignedAt": "2027-01-10T12:01:00Z",
              "acknowledgedAt": null,
              "pickupRequestedAt": null,
              "pickupStartedAt": null,
              "pickupReachedAt": null,
              "dropOffRequestedAt": null,
              "dropOffStartedAt": null,
              "dropOffReachedAt": null,
              "returnRequiredAt": null,
              "returnRequestedAt": null,
              "returnStartedAt": null,
              "returnReachedAt": null,
              "completedAt": null,
              "removedAt": null,
              "failedAttempts": 0,
              "nextAttemptAt": null
            }
            """;

    // The parcel of the mission is on board.
    public static final Route ROUTE = new Route("RT-038", LocalDate.of(2027, 1, 11), 3, List.of(
            new RouteStop(1, StopType.PICKUP, MISSION.deliveryId(), MISSION.reference(),
                    MISSION.pickup(), new BigDecimal("0.5"), new BigDecimal("0.001536"), true,
                    new BigDecimal("3.2"),
                    Instant.parse("2027-01-11T10:00:00Z"),
                    Instant.parse("2027-01-11T10:08:00Z")),
            new RouteStop(2, StopType.DROP_OFF, MISSION.deliveryId(), MISSION.reference(),
                    MISSION.destination(), new BigDecimal("0.5"), new BigDecimal("0.001536"), true,
                    new BigDecimal("8.4"),
                    Instant.parse("2027-01-11T10:58:00Z"), null)));

    public static final String ROUTE_BODY = """
            {
              "reference": "RT-038",
              "date": "2027-01-11",
              "version": 3,
              "completedStops": 1,
              "totalStops": 2,
              "remainingDistanceKm": 8.4,
              "load": {
                "parcelCount": 1,
                "weightKg": 0.5,
                "volumeM3": 0.001536
              },
              "stops": [
                {
                  "rank": 1,
                  "type": "PICKUP",
                  "status": "COMPLETED",
                  "deliveryId": "a18a512b-7f91-44ac-8f07-c5e29e2db311",
                  "deliveryReference": "LF-20270110-0042",
                  "acknowledged": true,
                  "address": {
                    "street": "Avenue Mohammed V",
                    "city": "Rabat",
                    "postalCode": "10000",
                    "countryCode": "MA",
                    "latitude": 34.016,
                    "longitude": -6.835
                  },
                  "timeWindow": {
                    "startAt": "2027-01-11T09:45:00Z",
                    "endAt": "2027-01-11T10:15:00Z"
                  },
                  "estimatedArrivalAt": "2027-01-11T10:00:00Z",
                  "completedAt": "2027-01-11T10:08:00Z"
                },
                {
                  "rank": 2,
                  "type": "DROP_OFF",
                  "status": "NEXT",
                  "deliveryId": "a18a512b-7f91-44ac-8f07-c5e29e2db311",
                  "deliveryReference": "LF-20270110-0042",
                  "acknowledged": true,
                  "address": {
                    "street": "Avenue Hassan II",
                    "city": "Salé",
                    "postalCode": null,
                    "countryCode": "MA",
                    "latitude": 34.038,
                    "longitude": -6.807
                  },
                  "timeWindow": {
                    "startAt": "2027-01-11T10:45:00Z",
                    "endAt": "2027-01-11T11:15:00Z"
                  },
                  "estimatedArrivalAt": "2027-01-11T10:58:00Z",
                  "completedAt": null
                }
              ]
            }
            """;

    public static Mission mission(
            MissionStatus status, Instant acknowledgedAt, Instant removedAt
    ) {
        return new Mission(MISSION.deliveryId(), MISSION.reference(), status,
                MISSION.route(), MISSION.pickup(), MISSION.destination(), MISSION.parcel(),
                MISSION.assignedAt(), acknowledgedAt, null, null, null, null, null, null,
                null, null, null, null, null, removedAt, 0, null);
    }

    public static Mission departing(Instant requestedAt) {
        return new Mission(MISSION.deliveryId(), MISSION.reference(), MissionStatus.ACKNOWLEDGED,
                MISSION.route(), MISSION.pickup(), MISSION.destination(), MISSION.parcel(),
                MISSION.assignedAt(), MISSION.assignedAt(), requestedAt, null, null, null, null, null,
                null, null, null, null, null, null, 0, null);
    }

    public static Mission leavingForTheDropOff(Instant requestedAt) {
        Instant before = MISSION.assignedAt();
        return new Mission(MISSION.deliveryId(), MISSION.reference(), MissionStatus.ACKNOWLEDGED,
                MISSION.route(), MISSION.pickup(), MISSION.destination(), MISSION.parcel(),
                before, before, before, before, before, requestedAt, null, null,
                null, null, null, null, null, null, 0, null);
    }

    // INC-014: Omar gives the parcel of MISSION to Sara.
    public static Transfer transfer(Transfer.Role role, Instant handedOverAt, Instant receivedAt) {
        return transfer(role, handedOverAt, receivedAt, null);
    }

    public static Transfer transfer(
            Transfer.Role role, Instant handedOverAt, Instant receivedAt, Instant resumedAt
    ) {
        return new Transfer(MISSION.deliveryId(), MISSION.reference(), "INC-014", role,
                receivedAt != null ? Transfer.Status.COMPLETED
                        : handedOverAt != null ? Transfer.Status.AWAITING_RECEIPT
                        : Transfer.Status.AWAITING_HANDOVER,
                new Transfer.Party("Omar", "Idrissi", "RT-032"),
                new Transfer.Party("Sara", "Amrani", "RT-041"),
                new Mission.Address("Meeting point INC-014", "Rabat", null, "MA",
                        new BigDecimal("34.01"), new BigDecimal("-6.85")),
                MISSION.parcel(), Instant.parse("2027-01-11T10:21:00Z"),
                handedOverAt, receivedAt, resumedAt);
    }

    public static UpdateDriver update(Driver.Identity identity) {
        return new UpdateDriver(DRIVER_ID, 1, identity, "RABAT", VEHICLE);
    }

    public static Driver.Identity identity(String email, String phoneNumber) {
        return new Driver.Identity("Youssef", "Test", email, phoneNumber);
    }

    private DriverFixtures() {
    }

    public static Driver driver(AccountStatus status) {
        return new Driver(DRIVER_ID, IDENTITY, RABAT, VEHICLE,
                status, Availability.OFFLINE, null, 1, NOW, NOW);
    }

    public static Driver onShift(AccountStatus status, Availability availability) {
        return new Driver(DRIVER_ID, IDENTITY, RABAT, VEHICLE,
                status, availability, NOW, 1, NOW, NOW);
    }
}
