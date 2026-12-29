package com.logiflow.driver.domain.exception.mission;

public class MissionRemovedException extends RuntimeException {

    public MissionRemovedException() {
        super("This mission is no longer assigned to the driver.");
    }
}
