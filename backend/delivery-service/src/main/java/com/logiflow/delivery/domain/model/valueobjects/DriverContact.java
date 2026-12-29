package com.logiflow.delivery.domain.model.valueobjects;

import java.util.UUID;

// Local copy of the part of a driver profile that a client may need.
public record DriverContact(UUID driverId, int version, String firstName, String lastName,
                            String phoneNumber, String vehicleBrand, String vehicleModel) {
}
