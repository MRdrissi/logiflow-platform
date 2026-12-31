package com.logiflow.driver.application.query;

import com.logiflow.driver.domain.exception.driver.DriverNotFoundException;
import com.logiflow.driver.domain.exception.mission.MissionNotFoundException;
import com.logiflow.driver.domain.model.mission.Mission;
import com.logiflow.driver.domain.repository.DriverStore;
import com.logiflow.driver.domain.repository.mission.MissionStore;

import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

// Reads only: unlike the profile, they never activate the account.
@Service
public class MissionQueries {

    public static final ZoneId LOCAL_ZONE = ZoneId.of("Africa/Casablanca");

    private final DriverStore drivers;
    private final MissionStore missions;
    private final Clock clock;

    public MissionQueries(DriverStore drivers, MissionStore missions, Clock clock) {
        this.drivers = drivers;
        this.missions = missions;
        this.clock = clock;
    }

    public List<Mission> list(String accountId) {
        return missions.findCurrent(driverId(accountId), today());
    }

    public Mission detail(String accountId, UUID deliveryId) {
        return missions.find(driverId(accountId), deliveryId)
                .map(mission -> mission.asSeenOn(today()))
                .orElseThrow(MissionNotFoundException::new);
    }

    private LocalDate today() {
        return LocalDate.now(clock.withZone(LOCAL_ZONE));
    }

    private UUID driverId(String accountId) {
        return drivers.findByAccount(accountId)
                .orElseThrow(DriverNotFoundException::new).id();
    }
}
