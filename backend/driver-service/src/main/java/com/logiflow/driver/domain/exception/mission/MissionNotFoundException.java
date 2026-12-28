package com.logiflow.driver.domain.exception.mission;

// Same answer for an unknown delivery and for the mission of another driver.
public class MissionNotFoundException extends RuntimeException {

    public MissionNotFoundException() {
        super("Mission not found.");
    }
}
