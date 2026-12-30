package com.logiflow.driver.domain.model.mission;

import com.logiflow.driver.domain.exception.mission.MissionNotAcknowledgedException;
import com.logiflow.driver.domain.exception.mission.MissionRemovedException;

import org.junit.jupiter.api.Test;

import static com.logiflow.driver.DriverFixtures.*;
import static org.junit.jupiter.api.Assertions.*;

class MissionTest {

    @Test
    void allowsTheDepartureOnlyAfterTheAcknowledgement() {
        assertThrows(MissionNotAcknowledgedException.class,
                MISSION::requireReadyForDeparture);
        assertDoesNotThrow(() -> mission(MissionStatus.ACKNOWLEDGED, NOW, null)
                .requireReadyForDeparture());
        // A departure repeated after the handover.
        assertDoesNotThrow(() -> mission(MissionStatus.COMPLETED, NOW, null)
                .requireReadyForDeparture());
    }

    @Test
    void refusesTheDepartureOfARemovedMissionEvenAcknowledged() {
        assertThrows(MissionRemovedException.class,
                () -> mission(MissionStatus.CANCELLED, NOW, NOW).requireReadyForDeparture());
    }
}
