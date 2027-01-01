package com.logiflow.driver.application.command.mission;

import com.logiflow.driver.domain.exception.driver.DriverNotFoundException;
import com.logiflow.driver.domain.exception.mission.MissionNotFoundException;
import com.logiflow.driver.domain.exception.mission.MissionRemovedException;
import com.logiflow.driver.domain.model.enums.AccountStatus;
import com.logiflow.driver.domain.model.mission.Mission;
import com.logiflow.driver.domain.model.mission.MissionStatus;
import com.logiflow.driver.domain.repository.DriverStore;
import com.logiflow.driver.domain.repository.mission.MissionStore;
import com.logiflow.driver.domain.service.MissionEvents;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionOperations;

import java.time.Clock;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static com.logiflow.driver.DriverFixtures.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AcknowledgeMissionHandlerTest {

    private static final UUID MISSION_ID = UUID.randomUUID();
    private static final UUID DELIVERY_ID = MISSION.deliveryId();

    private final DriverStore drivers = mock(DriverStore.class);
    private final MissionStore missions = mock(MissionStore.class);
    private final MissionEvents events = mock(MissionEvents.class);

    private final AcknowledgeMissionHandler handler = new AcknowledgeMissionHandler(
            drivers, missions, events, TransactionOperations.withoutTransaction(),
            Clock.fixed(NOW, ZoneOffset.UTC));

    @BeforeEach
    void storeDriver() {
        when(drivers.findByAccount("account-1"))
                .thenReturn(Optional.of(driver(AccountStatus.ACTIVE)));
    }

    private void stored(Mission mission) {
        when(missions.find(DRIVER_ID, DELIVERY_ID)).thenReturn(Optional.of(mission));
    }

    // The fixture driver is offline.
    @Test
    void savesAndPublishesTheAcknowledgement() {

        Mission acknowledged = mission(MissionStatus.ACKNOWLEDGED, NOW, null);
        when(missions.acknowledge(DRIVER_ID, DELIVERY_ID, NOW))
                .thenReturn(Optional.of(MISSION_ID));
        stored(acknowledged);

        assertEquals(acknowledged, handler.handle("account-1", DELIVERY_ID));
        verify(events).acknowledged(MISSION_ID, DELIVERY_ID, DRIVER_ID, NOW);
    }

    @Test
    void publishesNothingForARepeatedCommand() {

        Mission acknowledged =
                mission(MissionStatus.ACKNOWLEDGED, NOW.minusSeconds(60), null);
        stored(acknowledged);

        assertEquals(acknowledged, handler.handle("account-1", DELIVERY_ID));
        verifyNoInteractions(events);
    }

    // The delivery stays interrupted: only the route of the receiver has changed.
    @Test
    void publishesNothingForATransfer() {

        Mission incoming = mission(MissionStatus.INCOMING, NOW, null);
        stored(incoming);

        assertEquals(incoming, handler.handle("account-1", DELIVERY_ID));
        verify(missions).acknowledgeTransfer(DRIVER_ID, DELIVERY_ID, NOW);
        verifyNoInteractions(events);
    }

    @Test
    void explainsRefusals() {

        assertThrows(DriverNotFoundException.class,
                () -> handler.handle("account-2", DELIVERY_ID));
        assertThrows(MissionNotFoundException.class,
                () -> handler.handle("account-1", DELIVERY_ID));

        stored(mission(MissionStatus.REASSIGNED, null, NOW));
        assertThrows(MissionRemovedException.class,
                () -> handler.handle("account-1", DELIVERY_ID));

        verifyNoInteractions(events);
    }
}
