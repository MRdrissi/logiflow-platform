package com.logiflow.delivery.domain.model.valueobjects;

import java.util.UUID;

// Local copy of the part of a driver profile that a client may need, and of the account
// that identifies the driver. The account is null in the events published before SDA-187.
public record DriverContact(UUID driverId, int version, String firstName, String lastName,
                            String phoneNumber, String vehicleBrand, String vehicleModel,
                            String accountId) {
}
