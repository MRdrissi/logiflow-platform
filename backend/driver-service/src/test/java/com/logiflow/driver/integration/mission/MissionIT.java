package com.logiflow.driver.integration.mission;

import com.logiflow.driver.domain.model.Driver;
import com.logiflow.driver.domain.model.Vehicle;
import com.logiflow.driver.domain.model.enums.VehicleType;
import com.logiflow.driver.domain.model.mission.Mission;
import com.logiflow.driver.domain.model.mission.MissionStatus;
import com.logiflow.driver.domain.repository.DepotStore;
import com.logiflow.driver.domain.repository.DriverStore;
import com.logiflow.driver.domain.repository.mission.MissionStore;
import com.logiflow.driver.support.MissionRows;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static com.logiflow.driver.DriverFixtures.MISSION;
import static com.logiflow.driver.DriverFixtures.NOW;
import static org.junit.jupiter.api.Assertions.*;

// Each test is rolled back: no driver or mission remains in the schema.
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = "eureka.client.enabled=false"
)
@Transactional
class MissionIT {

    private static final LocalDate ROUTE_DATE = MISSION.route().date();

    @Autowired
    private MissionStore missions;

    @Autowired
    private DepotStore depots;

    @Autowired
    private DriverStore drivers;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private UUID youssef;
    private UUID sara;

    @BeforeEach
    void insertDrivers() {
        youssef = insertDriver();
        sara = insertDriver();
    }

    @Test
    void shouldRestoreTheMission() {

        UUID delivery = UUID.randomUUID();
        insert(youssef, delivery, MISSION.reference(), MissionStatus.ASSIGNED,
                MISSION.pickup().timeWindow().startAt(), MISSION.assignedAt());

        Mission expected = new Mission(delivery, MISSION.reference(), MISSION.status(),
                MISSION.route(), MISSION.pickup(), MISSION.destination(), MISSION.parcel(),
                MISSION.assignedAt(), null, null, null, null, null, null, null,
                null, null, null, null, null, null, 0, null);

        assertEquals(expected, missions.find(youssef, delivery).orElseThrow());
        assertEquals(List.of(expected), missions.findCurrent(youssef, ROUTE_DATE));
    }

    @Test
    void shouldHideTheMissionsOfAnotherDriver() {

        UUID delivery = assigned(youssef, "A", 9);

        assertTrue(missions.find(sara, delivery).isEmpty());
        assertTrue(missions.findCurrent(sara, ROUTE_DATE).isEmpty());
    }

    @Test
    void shouldOrderByPickupThenReference() {

        assigned(youssef, "C", 9);
        assigned(youssef, "B", 9);
        assigned(youssef, "A", 8);

        assertEquals(List.of("A", "B", "C"), references(ROUTE_DATE));
    }

    @Test
    void shouldListARemovedMissionUntilTheEndOfItsDay() {

        UUID delivery = UUID.randomUUID();
        insert(youssef, delivery, "REMOVED", MissionStatus.CANCELLED, pickupAt(9), NOW);
        assigned(youssef, "CURRENT", 10);

        assertEquals(List.of("REMOVED", "CURRENT"), references(ROUTE_DATE));
        assertEquals(List.of("CURRENT"), references(ROUTE_DATE.plusDays(1)));

        Mission removed = missions.find(youssef, delivery).orElseThrow();
        assertEquals(MissionStatus.CANCELLED, removed.status());
        assertNotNull(removed.removedAt());
    }

    @Test
    void shouldReturnOnlyTheLatestAssignment() {

        UUID delivery = UUID.randomUUID();
        insert(youssef, delivery, "A", MissionStatus.REASSIGNED, pickupAt(9), NOW);
        insert(youssef, delivery, "A", MissionStatus.ASSIGNED, pickupAt(9),
                NOW.plusSeconds(60));

        assertEquals(List.of("A"), references(ROUTE_DATE));
        assertEquals(MissionStatus.ASSIGNED,
                missions.find(youssef, delivery).orElseThrow().status());
    }

    @Test
    void shouldEnforceStatusAndRemovalTimeTogether() {
        UUID delivery = assigned(youssef, "A", 9);
        String update = "UPDATE MISSIONS SET STATUS = ?, REMOVED_AT = ? WHERE DELIVERY_ID = ?";
        assertThrows(DataIntegrityViolationException.class, () ->
                jdbcTemplate.update(update, "SCHEDULED", null, delivery.toString()));
        assertThrows(DataIntegrityViolationException.class, () ->
                jdbcTemplate.update(update, "ASSIGNED", NOW.atOffset(ZoneOffset.UTC), delivery.toString()));
        for (String reason : List.of("CANCELLED", "REASSIGNED")) {
            assertThrows(DataIntegrityViolationException.class, () ->
                    jdbcTemplate.update(update, reason, null, delivery.toString()));
        }
        // A completed mission needs its acknowledgement and its time.
        assertThrows(DataIntegrityViolationException.class, () ->
                jdbcTemplate.update(update, "COMPLETED", null, delivery.toString()));
    }

    @Test
    void shouldRefuseTwoCurrentMissionsForOneDelivery() {

        UUID delivery = assigned(youssef, "A", 9);

        assertThrows(DataIntegrityViolationException.class, () -> insert(
                sara, delivery, "A", MissionStatus.ACKNOWLEDGED, pickupAt(9), NOW));
    }

    private UUID assigned(UUID driver, String reference, int hour) {

        UUID delivery = UUID.randomUUID();
        insert(driver, delivery, reference, MissionStatus.ASSIGNED, pickupAt(hour), NOW);

        return delivery;
    }

    private void insert(
            UUID driver, UUID delivery, String reference, MissionStatus status,
            Instant pickupStart, Instant assignedAt
    ) {
        MissionRows.insert(jdbcTemplate, driver, delivery, reference, status,
                pickupStart, assignedAt);
    }

    private static Instant pickupAt(int hour) {
        return ROUTE_DATE.atTime(hour, 0).toInstant(ZoneOffset.UTC);
    }

    private List<String> references(LocalDate today) {
        return missions.findCurrent(youssef, today).stream().map(Mission::reference).toList();
    }

    private UUID insertDriver() {

        UUID id = UUID.randomUUID();
        String unique = id.toString().substring(0, 13);

        drivers.insert(Driver.create(id,
                new Driver.Identity("Youssef", "Test",
                        unique + "@example.com", "+212600000003"),
                depots.find("RABAT").orElseThrow(),
                new Vehicle(VehicleType.CAR, "Renault", "Kangoo", unique),
                NOW));

        return id;
    }
}
