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
    void hidesTheAddressesAfterTheDayOfTheRouteOnceEnded() {
        var day = MISSION.route().date();
        var ended = mission(MissionStatus.CANCELLED, NOW, NOW);

        assertSame(ended, ended.asSeenOn(day));
        // The parcel may still be on board.
        assertSame(MISSION, MISSION.asSeenOn(day.plusDays(1)));

        var hidden = ended.asSeenOn(day.plusDays(1));
        assertEquals(new Mission.Address(null, "Rabat", null, "MA", null, null), hidden.pickup().address());
        assertEquals("Salé", hidden.destination().address().city());
        assertNull(hidden.destination().address().street());
        assertNull(hidden.destination().address().latitude());
        assertEquals(ended.pickup().timeWindow(), hidden.pickup().timeWindow());
        assertEquals(ended.removedAt(), hidden.removedAt());
    }

    @Test
    void refusesTheDepartureOfARemovedMissionEvenAcknowledged() {
        assertThrows(MissionRemovedException.class,
                () -> mission(MissionStatus.CANCELLED, NOW, NOW).requireReadyForDeparture());
    }
}
