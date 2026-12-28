package com.logiflow.driver.integration.mission;

import com.logiflow.driver.domain.model.Driver;
import com.logiflow.driver.domain.model.Vehicle;
import com.logiflow.driver.domain.model.enums.VehicleType;
import com.logiflow.driver.domain.model.mission.Mission;
import com.logiflow.driver.domain.model.mission.MissionStatus;
import com.logiflow.driver.domain.repository.DepotStore;
import com.logiflow.driver.domain.repository.DriverStore;
import com.logiflow.driver.domain.repository.mission.MissionStore;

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

    // Assignment belongs to US-03-04, so the test writes the rows itself.
    private static final String INSERT = """
            INSERT INTO MISSIONS (
                MISSION_ID, DRIVER_ID, DELIVERY_ID, DELIVERY_REFERENCE, STATUS,
                ROUTE_REFERENCE, ROUTE_DATE,
                PICKUP_STREET, PICKUP_CITY, PICKUP_POSTAL_CODE, PICKUP_COUNTRY_CODE,
                PICKUP_LATITUDE, PICKUP_LONGITUDE, PICKUP_START_AT, PICKUP_END_AT,
                DESTINATION_STREET, DESTINATION_CITY, DESTINATION_COUNTRY_CODE,
                DESTINATION_LATITUDE, DESTINATION_LONGITUDE,
                DESTINATION_START_AT, DESTINATION_END_AT,
                PARCEL_CATEGORY, PARCEL_WEIGHT_KG, PARCEL_FRAGILE,
                ASSIGNED_AT, REMOVED_AT
            )
            VALUES (
                ?, ?, ?, ?, ?,
                'RT-038', DATE '2027-01-11',
                'Avenue Mohammed V', 'Rabat', '10000', 'MA',
                34.016, -6.835, ?, TIMESTAMP '2027-01-11 10:15:00 +00:00',
                'Avenue Hassan II', 'Salé', 'MA',
                34.038, -6.807,
                TIMESTAMP '2027-01-11 10:45:00 +00:00',
                TIMESTAMP '2027-01-11 11:15:00 +00:00',
                'DOCUMENTS', 0.5, 0,
                ?, ?
            )
            """;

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
        insert(youssef, delivery, MISSION.reference(), MissionStatus.SCHEDULED,
                MISSION.pickup().timeWindow().startAt(), MISSION.assignedAt());

        Mission expected = new Mission(delivery, MISSION.reference(), MISSION.status(),
                MISSION.route(), MISSION.pickup(), MISSION.destination(), MISSION.parcel(),
                MISSION.assignedAt(), null, null);

        assertEquals(expected, missions.find(youssef, delivery).orElseThrow());
        assertEquals(List.of(expected), missions.findCurrent(youssef, ROUTE_DATE));
    }

    @Test
    void shouldHideTheMissionsOfAnotherDriver() {

        UUID delivery = scheduled(youssef, "A", 9);

        assertTrue(missions.find(sara, delivery).isEmpty());
        assertTrue(missions.findCurrent(sara, ROUTE_DATE).isEmpty());
    }

    @Test
    void shouldOrderByPickupThenReference() {

        scheduled(youssef, "C", 9);
        scheduled(youssef, "B", 9);
        scheduled(youssef, "A", 8);

        assertEquals(List.of("A", "B", "C"), references(ROUTE_DATE));
    }

    @Test
    void shouldListARemovedMissionUntilTheEndOfItsDay() {

        UUID delivery = UUID.randomUUID();
        insert(youssef, delivery, "REMOVED", MissionStatus.CANCELLED, pickupAt(9), NOW);
        scheduled(youssef, "SCHEDULED", 10);

        assertEquals(List.of("REMOVED", "SCHEDULED"), references(ROUTE_DATE));
        assertEquals(List.of("SCHEDULED"), references(ROUTE_DATE.plusDays(1)));

        Mission removed = missions.find(youssef, delivery).orElseThrow();
        assertEquals(MissionStatus.CANCELLED, removed.status());
        assertNotNull(removed.removedAt());
    }

    @Test
    void shouldReturnOnlyTheLatestAssignment() {

        UUID delivery = UUID.randomUUID();
        insert(youssef, delivery, "A", MissionStatus.REASSIGNED, pickupAt(9), NOW);
        insert(youssef, delivery, "A", MissionStatus.SCHEDULED, pickupAt(9),
                NOW.plusSeconds(60));

        assertEquals(List.of("A"), references(ROUTE_DATE));
        assertEquals(MissionStatus.SCHEDULED,
                missions.find(youssef, delivery).orElseThrow().status());
    }

    @Test
    void shouldRefuseTwoCurrentMissionsForOneDelivery() {

        UUID delivery = scheduled(youssef, "A", 9);

        assertThrows(DataIntegrityViolationException.class, () -> insert(
                sara, delivery, "A", MissionStatus.SCHEDULED, pickupAt(9), NOW));
    }

    private UUID scheduled(UUID driver, String reference, int hour) {

        UUID delivery = UUID.randomUUID();
        insert(driver, delivery, reference, MissionStatus.SCHEDULED, pickupAt(hour), NOW);

        return delivery;
    }

    private void insert(
            UUID driver, UUID delivery, String reference, MissionStatus status,
            Instant pickupStart, Instant assignedAt
    ) {
        jdbcTemplate.update(INSERT,
                UUID.randomUUID().toString(), driver.toString(), delivery.toString(),
                reference, status.name(),
                pickupStart.atOffset(ZoneOffset.UTC),
                assignedAt.atOffset(ZoneOffset.UTC),
                status == MissionStatus.SCHEDULED
                        ? null : assignedAt.plusSeconds(30).atOffset(ZoneOffset.UTC));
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
