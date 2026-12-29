package com.logiflow.delivery.dto;

// A client sees the first name and the initial of the last name. An administrator sees both names.
public record AssignedDriver(String name, String phoneNumber, String vehicle) {

    public static AssignedDriver of(String firstName, String lastName, String phoneNumber,
                                    String brand, String model, boolean fullName) {
        String last = fullName ? lastName
                : lastName.substring(0, lastName.offsetByCodePoints(0, 1)) + ".";
        return new AssignedDriver(firstName + " " + last, phoneNumber, brand + " " + model);
    }
}
