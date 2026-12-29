package com.logiflow.driver.domain.exception.mission;

public class MissionNotAcknowledgedException extends RuntimeException {

    public MissionNotAcknowledgedException() {
        super("The mission must be acknowledged before the departure.");
    }
}
