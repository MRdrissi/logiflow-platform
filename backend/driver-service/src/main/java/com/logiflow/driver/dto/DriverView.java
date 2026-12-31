package com.logiflow.driver.dto;

import com.logiflow.driver.domain.model.Depot;
import com.logiflow.driver.domain.model.Driver;
import com.logiflow.driver.domain.model.Vehicle;
import com.logiflow.driver.domain.model.activity.CurrentWork;
import com.logiflow.driver.domain.model.enums.AccountStatus;
import com.logiflow.driver.domain.model.enums.Availability;
import com.logiflow.driver.domain.model.enums.VehicleType;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

// Driver body of the Driver Service contract, section 3.
public record DriverView(
        UUID id,
        String firstName,
        String lastName,
        String email,
        String phoneNumber,
        Depot depot,
        VehicleView vehicle,
        AccountStatus accountStatus,
        Availability availability,
        Instant shiftStartedAt,
        CurrentWork.Activity activity,
        LoadView load,
        int version,
        Instant createdAt,
        Instant updatedAt
) {

    public record VehicleView(
            VehicleType type, String brand, String model, String registrationNumber,
            BigDecimal maxWeightKg, BigDecimal maxVolumeM3
    ) {
    }

    public record LoadView(int parcelCount, BigDecimal weightKg, BigDecimal volumeM3) {
    }

    // Without the current work: only the administrator reads it here.
    public static DriverView from(Driver driver) {
        return from(driver, CurrentWork.NONE);
    }

    public static DriverView from(Driver driver, CurrentWork work) {

        Vehicle vehicle = driver.vehicle();

        return new DriverView(
                driver.id(),
                driver.identity().firstName(),
                driver.identity().lastName(),
                driver.identity().email(),
                driver.identity().phoneNumber(),
                driver.depot(),
                new VehicleView(vehicle.type(), vehicle.brand(), vehicle.model(),
                        vehicle.registrationNumber(),
                        Vehicle.MAX_WEIGHT_KG, Vehicle.MAX_VOLUME_M3),
                driver.accountStatus(),
                driver.availability(),
                driver.shiftStartedAt(),
                work.activity(),
                new LoadView(work.load().parcelCount(),
                        work.load().weightKg(), work.load().volumeM3()),
                driver.version(),
                driver.createdAt(),
                driver.updatedAt());
    }
}
