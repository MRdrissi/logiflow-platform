package com.logiflow.driver.domain.model;

import com.logiflow.driver.domain.exception.shift.AccountSuspendedException;
import com.logiflow.driver.domain.exception.shift.DriverOfflineException;
import com.logiflow.driver.domain.exception.update.DriverBusyException;
import com.logiflow.driver.domain.model.enums.AccountStatus;
import com.logiflow.driver.domain.model.enums.Availability;

import java.time.Instant;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

public record Driver(
        UUID id,
        Identity identity,
        Depot depot,
        Vehicle vehicle,
        AccountStatus accountStatus,
        Availability availability,
        // Null while the driver is offline.
        Instant shiftStartedAt,
        int version,
        Instant createdAt,
        Instant updatedAt
) {

    public static Driver create(
            UUID id, Identity identity, Depot depot, Vehicle vehicle, Instant now
    ) {
        return new Driver(id, identity, depot, vehicle,
                AccountStatus.PENDING, Availability.OFFLINE, null, 1, now, now);
    }

    // Nothing can be edited during a route. The availability never changes here.
    public Driver update(Identity identity, Depot depot, Vehicle vehicle, Instant now) {

        if (availability == Availability.BUSY) {
            throw new DriverBusyException();
        }

        // The invitation was sent to the previous address.
        boolean newInvitation = accountStatus.awaitsFirstAccess()
                && !this.identity.email().equals(identity.email());

        return new Driver(id, identity, depot, vehicle,
                newInvitation ? AccountStatus.PENDING : accountStatus,
                availability, shiftStartedAt, version + 1, createdAt, now);
    }

    // Repeating the command keeps the first start time.
    public Driver startShift(Instant now) {

        if (accountStatus == AccountStatus.SUSPENDED) {
            throw new AccountSuspendedException();
        }

        return availability == Availability.OFFLINE
                ? withAvailability(Availability.AVAILABLE, now, now)
                : this;
    }

    // Until parcels are tracked, BUSY is the only sign of a route or parcels on board.
    public Driver endShift(Instant now) {

        if (availability == Availability.BUSY) {
            throw new DriverBusyException();
        }

        return availability == Availability.AVAILABLE
                ? withAvailability(Availability.OFFLINE, null, now)
                : this;
    }

    public Driver startRoute(Instant now) {

        if (availability == Availability.OFFLINE) {
            throw new DriverOfflineException();
        }

        return availability == Availability.AVAILABLE
                ? withAvailability(Availability.BUSY, shiftStartedAt, now)
                : this;
    }

    public Driver endRoute(Instant now) {
        return availability == Availability.BUSY
                ? withAvailability(Availability.AVAILABLE, shiftStartedAt, now)
                : this;
    }

    // Ends the shift even during a route. The account stays as it is.
    public Driver becomeUnavailable(Instant now) {
        return availability == Availability.OFFLINE
                ? this
                : withAvailability(Availability.OFFLINE, null, now);
    }

    private Driver withAvailability(
            Availability availability, Instant shiftStartedAt, Instant now
    ) {
        return new Driver(id, identity, depot, vehicle, accountStatus,
                availability, shiftStartedAt, version + 1, createdAt, now);
    }

    public record Identity(
            String firstName,
            String lastName,
            String email,
            String phoneNumber
    ) {

        // Keycloak refuses these characters in names.
        private static final Pattern FORBIDDEN_IN_NAMES =
                Pattern.compile("[<>&\"$%!#?§;*~/\\\\|^=\\[\\]{}()\\p{Cntrl}]");

        private static final Pattern EMAIL = Pattern.compile(
                "[a-z0-9._%+'-]{1,64}@[a-z0-9-]+(\\.[a-z0-9-]+)+");

        private static final Pattern PHONE_NUMBER =
                Pattern.compile("\\+[0-9]{8,15}");

        public Identity {

            firstName = requireName(firstName, "Invalid first name");
            lastName = requireName(lastName, "Invalid last name");

            email = requireText(email, 254, "Invalid email")
                    .toLowerCase(Locale.ROOT);

            if (!EMAIL.matcher(email).matches()) {
                throw new IllegalArgumentException("Invalid email");
            }

            if (phoneNumber == null || !PHONE_NUMBER.matcher(phoneNumber).matches()) {
                throw new IllegalArgumentException("Invalid phone number");
            }
        }

        // Name and email are also stored in Keycloak.
        public boolean hasSameAccountData(Identity other) {
            return firstName.equals(other.firstName)
                    && lastName.equals(other.lastName)
                    && email.equals(other.email);
        }

        private static String requireName(String value, String message) {

            String name = requireText(value, 100, message);

            if (FORBIDDEN_IN_NAMES.matcher(name).find()) {
                throw new IllegalArgumentException(message);
            }

            return name;
        }
    }

    static String requireText(String value, int maxLength, String message) {

        if (value == null || value.isBlank() || value.strip().length() > maxLength) {
            throw new IllegalArgumentException(message);
        }

        return value.strip();
    }
}
