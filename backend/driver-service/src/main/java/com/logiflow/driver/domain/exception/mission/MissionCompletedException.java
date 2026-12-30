package com.logiflow.driver.domain.exception.mission;

public class MissionCompletedException extends RuntimeException {

    public MissionCompletedException() {
        super("This delivery is already completed.");
    }
}
