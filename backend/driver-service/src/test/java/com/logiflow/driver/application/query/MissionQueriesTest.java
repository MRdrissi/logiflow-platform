package com.logiflow.driver.application.query;

import com.logiflow.driver.domain.exception.driver.DriverNotFoundException;
import com.logiflow.driver.domain.exception.mission.MissionNotFoundException;
import com.logiflow.driver.domain.model.enums.AccountStatus;
import com.logiflow.driver.domain.model.mission.MissionStatus;
import com.logiflow.driver.domain.repository.DriverStore;
import com.logiflow.driver.domain.repository.mission.MissionStore;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.logiflow.driver.DriverFixtures.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MissionQueriesTest {

    private final DriverStore drivers = mock(DriverStore.class);
    private final MissionStore missions = mock(MissionStore.class);

    private MissionQueries at(String instant) {
        return new MissionQueries(drivers, missions,
                Clock.fixed(Instant.parse(instant), ZoneOffset.UTC));
    }

    @Test
    void usesTheMoroccanDay() {
        when(drivers.findByAccount("account-1"))
                .thenReturn(Optional.of(driver(AccountStatus.ACTIVE)));
        when(missions.findCurrent(DRIVER_ID, LocalDate.of(2025, 7, 11)))
                .thenReturn(List.of(MISSION));

        // 23:30 UTC was already the next day in Morocco. A past date is used on purpose:
        // the future offset depends on the time zone data of each Java version.
        assertEquals(List.of(MISSION), at("2025-07-10T23:30:00Z").list("account-1"));
    }

    @Test
    void hidesTheAddressesOfAnEndedMissionTheNextDay() {
        when(drivers.findByAccount("account-1"))
                .thenReturn(Optional.of(driver(AccountStatus.ACTIVE)));
        when(missions.find(DRIVER_ID, MISSION.deliveryId()))
                .thenReturn(Optional.of(mission(MissionStatus.CANCELLED, NOW, NOW)));

        assertNotNull(at("2027-01-11T12:00:00Z").detail("account-1", MISSION.deliveryId())
                .pickup().address().street());
        assertNull(at("2027-01-12T12:00:00Z").detail("account-1", MISSION.deliveryId())
                .pickup().address().street());
    }

    @Test
    void neverActivatesTheAccount() {
        when(drivers.findByAccount("account-1"))
                .thenReturn(Optional.of(driver(AccountStatus.SENT)));

        at("2027-01-10T12:00:00Z").list("account-1");

        verify(drivers, never()).activate(any());
    }

    @Test
    void refusesAnUnknownDriverOrMission() {
        when(drivers.findByAccount("account-1"))
                .thenReturn(Optional.of(driver(AccountStatus.ACTIVE)));

        MissionQueries queries = at("2027-01-10T12:00:00Z");

        assertThrows(DriverNotFoundException.class, () -> queries.list("other"));
        assertThrows(MissionNotFoundException.class,
                () -> queries.detail("account-1", UUID.randomUUID()));
    }
}
