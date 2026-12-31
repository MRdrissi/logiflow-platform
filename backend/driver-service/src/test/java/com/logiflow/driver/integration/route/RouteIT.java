package com.logiflow.driver.integration.route;

import com.logiflow.driver.domain.model.Driver;
import com.logiflow.driver.domain.model.Vehicle;
import com.logiflow.driver.domain.model.activity.CurrentWork;
import com.logiflow.driver.domain.model.activity.CurrentWork.Activity;
import com.logiflow.driver.domain.model.activity.CurrentWork.ActivityStatus;
import com.logiflow.driver.domain.model.enums.VehicleType;
import com.logiflow.driver.domain.model.mission.MissionStatus;
import com.logiflow.driver.domain.model.route.Route;
import com.logiflow.driver.domain.model.route.RouteStop;
import com.logiflow.driver.domain.model.route.StopType;
import com.logiflow.driver.domain.repository.DepotStore;
import com.logiflow.driver.domain.repository.DriverStore;
import com.logiflow.driver.domain.repository.route.CurrentWorkStore;
import com.logiflow.driver.domain.repository.route.RouteStore;
import com.logiflow.driver.support.MissionRows;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Date;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.logiflow.driver.DriverFixtures.MISSION;
import static com.logiflow.driver.DriverFixtures.NOW;
import static org.junit.jupiter.api.Assertions.*;

// Each test is rolled back: no driver, mission or route remains in the schema.
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = "eureka.client.enabled=false"
)
@Transactional
class RouteIT {

    private static final LocalDate TODAY = MISSION.route().date();

    @Autowired
    private RouteStore routes;

    @Autowired
    private CurrentWorkStore works;

    @Autowired
    private DepotStore depots;

    @Autowired
    private DriverStore drivers;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final UUID driver = UUID.randomUUID();
    private final String unique = driver.toString().substring(0, 13);

    @BeforeEach
    void insertDriver() {
        drivers.insert(Driver.create(driver,
                new Driver.Identity("Youssef", "Test",
                        unique + "@example.com", "+212600000003"),
                depots.find("RABAT").orElseThrow(),
                new Vehicle(VehicleType.CAR, "Renault", "Kangoo", unique),
                NOW));
    }

    @Test
    void shouldRestoreTheOrderedStops() {

        UUID delivery = UUID.randomUUID();
        String reference = insertRoute("A", TODAY, delivery, true);

        Route expected = new Route(reference, TODAY, 3, List.of(
                new RouteStop(1, StopType.PICKUP, delivery, "LF-1", MISSION.pickup(),
                        new BigDecimal("0.5"), new BigDecimal("0.001536"), true,
                        new BigDecimal("3.2"), NOW, NOW),
                new RouteStop(2, StopType.DROP_OFF, delivery, "LF-1", MISSION.destination(),
                        new BigDecimal("0.5"), new BigDecimal("0.001536"), true,
                        new BigDecimal("8.4"), null, null)));

        assertEquals(expected, routes.find(driver, reference).orElseThrow());
        assertEquals(expected, routes.findCurrent(driver, TODAY).orElseThrow());
    }

    @Test
    void shouldHideTheRouteOfAnotherDriver() {

        String reference = insertRoute("A", TODAY, UUID.randomUUID(), false);

        assertTrue(routes.find(UUID.randomUUID(), reference).isEmpty());
        assertTrue(routes.findCurrent(UUID.randomUUID(), TODAY).isEmpty());
    }

    @Test
    void shouldFindTheRouteOfAnAssignment() {

        String reference = insertRoute("A", TODAY, UUID.randomUUID(), false);
        UUID id = UUID.fromString(jdbcTemplate.queryForObject(
                "SELECT ROUTE_ID FROM ROUTES WHERE ROUTE_REFERENCE = ?", String.class, reference));

        assertEquals(routes.find(driver, reference), routes.findById(id));
        assertTrue(routes.findById(UUID.randomUUID()).isEmpty());
    }

    @Test
    void shouldReturnTheNextRouteWhenTheCurrentOneIsFinished() {

        String finished = insertRoute("A", TODAY, UUID.randomUUID(), true);
        String next = insertRoute("B", TODAY.plusDays(1), UUID.randomUUID(), false);

        assertEquals(finished, current());

        complete(finished, 2);

        assertEquals(next, current());
        assertTrue(routes.find(driver, finished).orElseThrow().nextStop().isEmpty());
    }

    @Test
    void shouldKeepAPastRouteOnlyWhenStarted() {

        String past = insertRoute("A", TODAY.minusDays(1), UUID.randomUUID(), false);

        assertTrue(routes.findCurrent(driver, TODAY).isEmpty());

        complete(past, 1);

        assertEquals(past, current());
    }

    @Test
    void shouldKeepARouteWithoutStopsReadable() {

        String reference = insertRoute("A", TODAY, UUID.randomUUID(), false);
        jdbcTemplate.update("DELETE FROM ROUTE_STOPS WHERE ROUTE_REFERENCE = ?", reference);

        assertTrue(routes.findCurrent(driver, TODAY).isEmpty());
        assertEquals(List.of(), routes.find(driver, reference).orElseThrow().stops());
    }

    @Test
    void shouldShowOnlyAStartedRouteInTheActivity() {

        UUID other = UUID.randomUUID();
        String reference = insertRoute("A", TODAY, UUID.randomUUID(), false);
        insertRoute("B", TODAY.plusDays(1), UUID.randomUUID(), false);

        // Planned only: the driver has not left yet.
        assertEquals(Map.of(driver, CurrentWork.NONE, other, CurrentWork.NONE),
                works.find(List.of(driver, other), TODAY));

        // On the way to the first pickup.
        becomeBusy();
        assertEquals(new Activity(ActivityStatus.IN_PROGRESS, reference, 0, 2, NOW),
                work().activity());
        assertEquals(0, work().load().parcelCount());

        complete(reference, 1);
        assertEquals(new Activity(ActivityStatus.IN_PROGRESS, reference, 1, 2, null),
                work().activity());
        assertEquals(1, work().load().parcelCount());
        assertEquals(0, new BigDecimal("0.5").compareTo(work().load().weightKg()));
        assertEquals(0, new BigDecimal("0.001536").compareTo(work().load().volumeM3()));
    }

    @Test
    void shouldKeepAParcelThatCouldNotBeDelivered() {

        String reference = insertRoute("A", TODAY, UUID.randomUUID(), true);
        becomeBusy();

        // No other attempt is planned: the drop-off leaves the route.
        jdbcTemplate.update("DELETE FROM ROUTE_STOPS WHERE ROUTE_REFERENCE = ? AND STOP_RANK = 2",
                reference);
        jdbcTemplate.update("""
                UPDATE MISSIONS SET ROUTE_REFERENCE = ?, FAILED_ATTEMPTS = 2
                WHERE DRIVER_ID = ?
                """, reference, driver.toString());

        assertEquals(new Activity(ActivityStatus.IN_PROGRESS, reference, 1, 1, null),
                work().activity());
        assertEquals(1, work().load().parcelCount());
    }

    private CurrentWork work() {
        return works.find(List.of(driver), TODAY).get(driver);
    }

    private void becomeBusy() {
        jdbcTemplate.update("UPDATE DRIVERS SET AVAILABILITY = 'BUSY', "
                + "SHIFT_STARTED_AT = SYSTIMESTAMP WHERE DRIVER_ID = ?", driver.toString());
    }

    private String current() {
        return routes.findCurrent(driver, TODAY).orElseThrow().reference();
    }

    // The planning belongs to US-03-04, so the test writes the rows itself.
    // The drop-off is inserted first: only the rank gives the order.
    private String insertRoute(String name, LocalDate date, UUID delivery, boolean started) {

        String reference = name + "-" + unique;

        String mission = MissionRows.insert(jdbcTemplate, driver, delivery, "LF-1",
                MissionStatus.ACKNOWLEDGED, MISSION.pickup().timeWindow().startAt(), NOW);

        jdbcTemplate.update("""
                INSERT INTO ROUTES (ROUTE_REFERENCE, DRIVER_ID, ROUTE_DATE, ROUTE_VERSION, ROUTE_ID)
                VALUES (?, ?, ?, 3, ?)
                """, reference, driver.toString(), Date.valueOf(date), UUID.randomUUID().toString());
        insertStop(reference, 2, StopType.DROP_OFF, mission, "8.4", null);
        insertStop(reference, 1, StopType.PICKUP, mission, "3.2", NOW);
        if (started) {
            complete(reference, 1);
        }
        return reference;
    }

    private void insertStop(
            String reference, int rank, StopType type, String mission,
            String distanceKm, Instant estimatedArrivalAt
    ) {
        jdbcTemplate.update("""
                INSERT INTO ROUTE_STOPS (
                    ROUTE_REFERENCE, STOP_RANK, STOP_TYPE, MISSION_ID,
                    DISTANCE_KM, ESTIMATED_ARRIVAL_AT
                )
                VALUES (?, ?, ?, ?, ?, ?)
                """,
                reference, rank, type.name(), mission, new BigDecimal(distanceKm),
                estimatedArrivalAt == null
                        ? null : estimatedArrivalAt.atOffset(ZoneOffset.UTC));
    }

    private void complete(String reference, int rank) {
        jdbcTemplate.update("""
                UPDATE ROUTE_STOPS
                SET COMPLETED_AT = ?
                WHERE ROUTE_REFERENCE = ?
                  AND STOP_RANK = ?
                """,
                NOW.atOffset(ZoneOffset.UTC), reference, rank);
    }
}
