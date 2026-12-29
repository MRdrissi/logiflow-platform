package com.logiflow.driver.integration.mission;

import com.logiflow.driver.application.command.mission.StartPickupHandler;
import com.logiflow.driver.domain.exception.mission.MissionRemovedException;
import com.logiflow.driver.domain.exception.shift.DriverOfflineException;
import com.logiflow.driver.domain.model.Driver;
import com.logiflow.driver.domain.model.Vehicle;
import com.logiflow.driver.domain.model.enums.Availability;
import com.logiflow.driver.domain.model.enums.VehicleType;
import com.logiflow.driver.domain.model.mission.Mission;
import com.logiflow.driver.domain.repository.DepotStore;
import com.logiflow.driver.domain.repository.DriverStore;
import com.logiflow.driver.domain.repository.mission.MissionStore;
import com.logiflow.driver.domain.service.assignment.DeliveryJob;
import com.logiflow.driver.infrastructure.persistence.AssignmentStore;
import com.logiflow.driver.support.DriverEventsQueue;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionOperations;

import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static com.logiflow.driver.DriverFixtures.MISSION;
import static org.junit.jupiter.api.Assertions.*;

// The transactions are committed, so each test deletes its messages, mission and driver.
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = "eureka.client.enabled=false"
)
class StartPickupIT {

    @Autowired
    private StartPickupHandler startPickup;

    @Autowired
    private MissionStore missions;

    @Autowired
    private AssignmentStore assignments;

    @Autowired
    private DepotStore depots;

    @Autowired
    private DriverStore drivers;

    @Autowired
    private TransactionOperations transactions;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Value("${spring.datasource.url}")
    private String jdbcUrl;

    @Value("${ORACLE_DELIVERY_PASSWORD}")
    private String deliveryPassword;

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final UUID driver = UUID.randomUUID();
    private final UUID delivery = UUID.randomUUID();
    private final UUID route = UUID.randomUUID();
    // The route is planned today, whatever the day of the test.
    private final Instant now = Instant.now();
    private final String accountId = UUID.randomUUID().toString();

    private DriverEventsQueue queue;

    @BeforeEach
    void assignMission() throws SQLException {

        String unique = driver.toString().substring(0, 13);

        queue = new DriverEventsQueue(jdbcUrl, deliveryPassword);
        transactions.executeWithoutResult(status -> {
            drivers.insert(Driver.create(driver,
                    new Driver.Identity("Youssef", "Test",
                            unique + "@example.com", "+212600000003"),
                    depots.find("RABAT").orElseThrow(),
                    new Vehicle(VehicleType.CAR, "Renault", "Kangoo", unique),
                    now));
            drivers.linkAccount(driver, accountId);
            drivers.activate(accountId);
            drivers.update(drivers.lock(driver).orElseThrow().startShift(now));

            assignments.lock(delivery);
            assignments.remember(delivery, UUID.randomUUID(), new DeliveryJob("A",
                    stop(MISSION.pickup(), Duration.ofHours(1)),
                    stop(MISSION.destination(), Duration.ofHours(2)),
                    new DeliveryJob.Load("DOCUMENTS", BigDecimal.ONE, false, BigDecimal.ONE)), now);
            assignments.confirm(delivery, driver, route, now);
            missions.acknowledge(driver, delivery, now);
        });
    }

    private Mission.Stop stop(Mission.Stop stop, Duration delay) {
        return new Mission.Stop(stop.address(), new Mission.TimeWindow(
                now.plus(delay), now.plus(delay).plus(Duration.ofMinutes(30))));
    }

    @AfterEach
    void cleanup() throws SQLException {
        executor.shutdownNow();
        try (DriverEventsQueue opened = queue) {
            opened.remove(this::isOurs);
        } finally {
            jdbcTemplate.update("DELETE FROM ROUTE_STOPS WHERE ROUTE_REFERENCE IN "
                    + "(SELECT ROUTE_REFERENCE FROM ROUTES WHERE DRIVER_ID = ?)", driver.toString());
            jdbcTemplate.update("DELETE FROM MISSIONS WHERE DRIVER_ID = ?", driver.toString());
            jdbcTemplate.update("DELETE FROM ROUTES WHERE DRIVER_ID = ?", driver.toString());
            jdbcTemplate.update("DELETE FROM ASSIGNMENT_REQUESTS WHERE DELIVERY_ID = ?",
                    delivery.toString());
            jdbcTemplate.update("DELETE FROM DRIVERS WHERE DRIVER_ID = ?", driver.toString());
        }
    }

    @Test
    void shouldAskOnceForTheDeparture() throws SQLException {

        Mission first = startPickup.handle(accountId, delivery);

        assertNotNull(first.pickupRequestedAt());
        assertNull(first.pickupStartedAt());
        assertEquals(first, startPickup.handle(accountId, delivery));
        assertEquals(Availability.BUSY, availability());

        List<JsonNode> messages = messages();
        assertEquals(1, messages.size());

        JsonNode message = messages.get(0);
        assertEquals("DeliveryPickupRequested", message.get("type").asString());
        assertEquals("Mission", message.at("/aggregate/type").asString());
        assertEquals(3, message.at("/aggregate/version").asInt());
        assertEquals(driver.toString(), message.at("/payload/driverId").asString());
        assertEquals(route.toString(), message.at("/payload/routeId").asString());
        assertEquals(first.pickupRequestedAt(),
                Instant.parse(message.get("occurredAt").asString()));
    }

    @Test
    void shouldSaveNothingForADriverWhoIsNotOnShift() throws SQLException {

        transactions.executeWithoutResult(status ->
                drivers.update(drivers.lock(driver).orElseThrow().endShift(now)));

        assertThrows(DriverOfflineException.class,
                () -> startPickup.handle(accountId, delivery));
        assertNull(stored().pickupRequestedAt());
        assertEquals(0, messages().size());
    }

    @Test
    void shouldPublishOnceForTwoSimultaneousCommands() throws Exception {

        Future<Mission> second = whileUncommitted(
                () -> startPickup.handle(accountId, delivery));

        assertEquals(stored(), second.get(30, TimeUnit.SECONDS));
        assertEquals(1, messages().size());
    }

    @Test
    void shouldRefuseWhenTheCancellationWins() throws SQLException {

        Future<Mission> late = whileUncommitted(() -> assignments.cancel(delivery, now));

        assertInstanceOf(MissionRemovedException.class, assertThrows(
                ExecutionException.class, () -> late.get(30, TimeUnit.SECONDS)).getCause());
        assertEquals(Availability.AVAILABLE, availability());
        assertEquals(0, messages().size());
    }

    private Availability availability() {
        return drivers.find(driver).orElseThrow().availability();
    }

    // The first change is not committed yet when the departure starts.
    private Future<Mission> whileUncommitted(Runnable first) {
        return transactions.execute(status -> {
            first.run();
            Future<Mission> submitted = executor.submit(
                    () -> startPickup.handle(accountId, delivery));
            assertThrows(TimeoutException.class, () -> submitted.get(1, TimeUnit.SECONDS));
            return submitted;
        });
    }

    private Mission stored() {
        return missions.find(driver, delivery).orElseThrow();
    }

    private List<JsonNode> messages() throws SQLException {
        return queue.messages(message -> delivery.toString()
                .equals(message.at("/payload/deliveryId").asString("")));
    }

    private boolean isOurs(JsonNode message) {
        return delivery.toString().equals(message.at("/payload/deliveryId").asString(""))
                || driver.toString().equals(message.at("/aggregate/id").asString(""));
    }
}
