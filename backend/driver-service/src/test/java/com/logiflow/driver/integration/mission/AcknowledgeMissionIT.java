package com.logiflow.driver.integration.mission;

import com.logiflow.driver.application.command.mission.AcknowledgeMissionHandler;
import com.logiflow.driver.domain.exception.mission.MissionRemovedException;
import com.logiflow.driver.domain.model.Driver;
import com.logiflow.driver.domain.model.Vehicle;
import com.logiflow.driver.domain.model.enums.VehicleType;
import com.logiflow.driver.domain.model.mission.Mission;
import com.logiflow.driver.domain.model.mission.MissionStatus;
import com.logiflow.driver.domain.repository.DepotStore;
import com.logiflow.driver.domain.repository.DriverStore;
import com.logiflow.driver.domain.repository.mission.MissionStore;
import com.logiflow.driver.support.DriverEventsQueue;
import com.logiflow.driver.support.MissionRows;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionOperations;

import tools.jackson.databind.JsonNode;

import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static com.logiflow.driver.DriverFixtures.NOW;
import static org.junit.jupiter.api.Assertions.*;

// The transactions are committed, so each test deletes its messages, mission and driver.
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = "eureka.client.enabled=false"
)
class AcknowledgeMissionIT {

    @Autowired
    private AcknowledgeMissionHandler acknowledge;

    @Autowired
    private MissionStore missions;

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
    private final String accountId = UUID.randomUUID().toString();

    private DriverEventsQueue queue;

    @BeforeEach
    void assignMission() throws SQLException {

        String unique = driver.toString().substring(0, 13);

        queue = new DriverEventsQueue(jdbcUrl, deliveryPassword);
        drivers.insert(Driver.create(driver,
                new Driver.Identity("Youssef", "Test",
                        unique + "@example.com", "+212600000003"),
                depots.find("RABAT").orElseThrow(),
                new Vehicle(VehicleType.CAR, "Renault", "Kangoo", unique),
                NOW));
        drivers.linkAccount(driver, accountId);
        MissionRows.insert(jdbcTemplate, driver, delivery, "A", MissionStatus.ASSIGNED,
                NOW.plusSeconds(3600), NOW);
    }

    @AfterEach
    void cleanup() throws SQLException {
        executor.shutdownNow();
        try (DriverEventsQueue opened = queue) {
            opened.remove(this::isOurs);
        } finally {
            jdbcTemplate.update("DELETE FROM MISSIONS WHERE DRIVER_ID = ?", driver.toString());
            jdbcTemplate.update("DELETE FROM DRIVERS WHERE DRIVER_ID = ?", driver.toString());
        }
    }

    @Test
    void shouldSaveAndPublishOnce() throws SQLException {

        Mission first = acknowledge.handle(accountId, delivery);

        assertEquals(MissionStatus.ACKNOWLEDGED, first.status());
        assertNotNull(first.acknowledgedAt());
        assertEquals(first, acknowledge.handle(accountId, delivery));

        List<JsonNode> messages = messages();
        assertEquals(1, messages.size());

        JsonNode message = messages.get(0);
        assertEquals("DeliveryAcknowledged", message.get("type").asString());
        assertEquals("Mission", message.at("/aggregate/type").asString());
        assertEquals(2, message.at("/aggregate/version").asInt());
        assertEquals(driver.toString(), message.at("/payload/driverId").asString());
        assertEquals(first.acknowledgedAt(),
                Instant.parse(message.at("/payload/acknowledgedAt").asString()));
    }

    @Test
    void shouldIgnoreTheMissionOfAnotherDriver() throws SQLException {

        Optional<UUID> acknowledged = transactions.execute(status ->
                missions.acknowledge(UUID.randomUUID(), delivery, NOW));

        assertEquals(Optional.empty(), acknowledged);
        assertEquals(MissionStatus.ASSIGNED, stored().status());
        assertEquals(0, messages().size());
    }

    @Test
    void shouldPublishNothingAfterARollback() throws SQLException {

        transactions.executeWithoutResult(status -> {
            acknowledge.handle(accountId, delivery);
            status.setRollbackOnly();
        });

        assertEquals(MissionStatus.ASSIGNED, stored().status());
        assertEquals(0, messages().size());
    }

    @Test
    void shouldPublishOnceForTwoSimultaneousCommands() throws Exception {

        Future<Mission> second = whileUncommitted(
                () -> acknowledge.handle(accountId, delivery));

        assertEquals(stored(), second.get(30, TimeUnit.SECONDS));
        assertEquals(1, messages().size());
    }

    @Test
    void shouldRefuseWhenTheRemovalWins() throws SQLException {

        Future<Mission> late = whileUncommitted(() -> jdbcTemplate.update(
                "UPDATE MISSIONS SET STATUS = 'CANCELLED', REMOVED_AT = SYSTIMESTAMP "
                        + "WHERE DELIVERY_ID = ?", delivery.toString()));

        assertInstanceOf(MissionRemovedException.class, assertThrows(
                ExecutionException.class, () -> late.get(30, TimeUnit.SECONDS)).getCause());
        assertEquals(0, messages().size());
    }

    // The first change is not committed yet when the acknowledgement starts.
    private Future<Mission> whileUncommitted(Runnable first) {
        return transactions.execute(status -> {
            first.run();
            Future<Mission> submitted = executor.submit(
                    () -> acknowledge.handle(accountId, delivery));
            assertThrows(TimeoutException.class, () -> submitted.get(1, TimeUnit.SECONDS));
            return submitted;
        });
    }

    private Mission stored() {
        return missions.find(driver, delivery).orElseThrow();
    }

    private List<JsonNode> messages() throws SQLException {
        return queue.messages(this::isOurs);
    }

    private boolean isOurs(JsonNode message) {
        return delivery.toString().equals(message.at("/payload/deliveryId").asString(""));
    }
}
