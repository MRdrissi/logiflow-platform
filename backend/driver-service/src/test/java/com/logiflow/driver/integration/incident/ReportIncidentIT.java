package com.logiflow.driver.integration.incident;

import com.logiflow.driver.application.command.incident.ReportIncidentHandler;
import com.logiflow.driver.application.query.IncidentQueries;
import com.logiflow.driver.domain.command.ReportIncident;
import com.logiflow.driver.domain.exception.driver.DriverNotFoundException;
import com.logiflow.driver.domain.exception.incident.IncidentNotFoundException;
import com.logiflow.driver.domain.exception.mission.MissionRemovedException;
import com.logiflow.driver.domain.model.Driver;
import com.logiflow.driver.domain.model.Vehicle;
import com.logiflow.driver.domain.model.enums.VehicleType;
import com.logiflow.driver.domain.model.incident.Incident;
import com.logiflow.driver.domain.model.incident.IncidentReason;
import com.logiflow.driver.domain.model.incident.IncidentScope;
import com.logiflow.driver.domain.model.incident.IncidentStepType;
import com.logiflow.driver.domain.model.mission.Mission;
import com.logiflow.driver.domain.repository.DepotStore;
import com.logiflow.driver.domain.repository.DriverStore;
import com.logiflow.driver.domain.repository.incident.IncidentFilter;
import com.logiflow.driver.domain.repository.mission.MissionStore;
import com.logiflow.driver.domain.service.assignment.DeliveryJob;
import com.logiflow.driver.infrastructure.messaging.DeliveryEnvelope;
import com.logiflow.driver.infrastructure.messaging.tracking.DriverPositionHandler;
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
import java.time.Clock;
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

// The transactions are committed, so each test deletes its messages, incidents, mission and driver.
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = "eureka.client.enabled=false"
)
class ReportIncidentIT {

    @Autowired
    private ReportIncidentHandler report;

    @Autowired
    private IncidentQueries incidents;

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

    private DriverPositionHandler positions;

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

        positions = new DriverPositionHandler(jdbcTemplate, Clock.systemUTC());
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
                    stop(MISSION.pickup(), Duration.ZERO),
                    stop(MISSION.destination(), Duration.ofHours(1)),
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
            for (String table : List.of("INCIDENT_STEPS", "INCIDENT_OPERATIONS", "INCIDENTS")) {
                jdbcTemplate.update("DELETE FROM " + table + " WHERE INCIDENT_ID IN "
                        + "(SELECT INCIDENT_ID FROM INCIDENTS WHERE DRIVER_ID = ?)", driver.toString());
            }
            jdbcTemplate.update("DELETE FROM ROUTE_STOPS WHERE ROUTE_REFERENCE IN "
                    + "(SELECT ROUTE_REFERENCE FROM ROUTES WHERE DRIVER_ID = ?)", driver.toString());
            jdbcTemplate.update("DELETE FROM MISSIONS WHERE DRIVER_ID = ?", driver.toString());
            jdbcTemplate.update("DELETE FROM ROUTES WHERE DRIVER_ID = ?", driver.toString());
            jdbcTemplate.update("DELETE FROM ASSIGNMENT_REQUESTS WHERE DELIVERY_ID = ?",
                    delivery.toString());
            jdbcTemplate.update("DELETE FROM DRIVER_POSITIONS WHERE DRIVER_ID = ?", driver.toString());
            jdbcTemplate.update("DELETE FROM DRIVERS WHERE DRIVER_ID = ?", driver.toString());
        }
    }

    private DeliveryEnvelope position(String latitude, String longitude, Instant measuredAt) {
        return DeliveryEnvelope.parse("""
                {"messageId": "%1$s", "type": "DriverPositionRecorded", "schemaVersion": 1,
                 "aggregate": {"type": "Tour", "id": "%1$s", "version": 1},
                 "occurredAt": "%2$s", "correlationId": "%1$s",
                 "payload": {"driverId": "%3$s", "latitude": %4$s, "longitude": %5$s, "measuredAt": "%2$s"}}
                """.formatted(UUID.randomUUID(), measuredAt, driver, latitude, longitude));
    }

    private ReportIncident breakdown(UUID key) {
        return new ReportIncident(key, IncidentScope.ROUTE, IncidentReason.VEHICLE_BREAKDOWN,
                "The van will not start.", null);
    }

    private ReportIncident notCompliant(UUID key) {
        return new ReportIncident(key, IncidentScope.DELIVERY,
                IncidentReason.PARCEL_NOT_COMPLIANT, null, delivery);
    }

    @Test
    void shouldSaveAndPublishAnIncidentOnce() throws SQLException {

        UUID key = UUID.randomUUID();
        transactions.executeWithoutResult(status -> assignments.collect(delivery, driver, route, now));

        // The tracking service sends the positions in any order.
        positions.handle(position("33.957", "-6.87", now.plusSeconds(20)));
        positions.handle(position("33.9", "-6.8", now.plusSeconds(10)));

        Incident incident = report.handle(accountId, breakdown(key));

        assertTrue(incident.reference().matches("INC-[0-9]{3,}"), incident.reference());
        assertEquals("The van will not start.", incident.description());
        assertEquals(new Incident.Reporter(driver, "Youssef", "Test"), incident.reportedBy());
        assertEquals(route, incident.route().id());
        assertEquals(new Incident.Position(new BigDecimal("33.957"), new BigDecimal("-6.87")),
                incident.position());
        assertEquals(List.of(new Incident.Operation(delivery, "A", true)), incident.operations());
        assertEquals(List.of(new Incident.Step(IncidentStepType.REPORTED, incident.reportedAt(), null, null, null, null)),
                incident.timeline());

        assertEquals(incident, report.handle(accountId, breakdown(key)));

        List<JsonNode> messages = messages();
        assertEquals(1, messages.size());

        JsonNode message = messages.get(0);
        assertEquals("IncidentReported", message.get("type").asString());
        assertEquals("Incident", message.at("/aggregate/type").asString());
        assertEquals(key.toString(), message.at("/aggregate/id").asString());
        assertEquals(1, message.at("/aggregate/version").asInt());
        assertEquals(incident.reference(), message.at("/payload/reference").asString());
        assertEquals("ROUTE", message.at("/payload/scope").asString());
        assertEquals("VEHICLE_BREAKDOWN", message.at("/payload/reason").asString());
        assertEquals(route.toString(), message.at("/payload/routeId").asString());
        assertEquals(delivery.toString(), message.at("/payload/deliveries/0/deliveryId").asString());
        assertTrue(message.at("/payload/deliveries/0/parcelOnBoard").asBoolean());
        assertEquals(6, message.get("payload").size());
        assertEquals(incident.reportedAt(), Instant.parse(message.get("occurredAt").asString()));
    }

    @Test
    void shouldShowTheIncidentsOfADelivery() {

        Incident first = report.handle(accountId, notCompliant(UUID.randomUUID()));
        Incident second = report.handle(accountId, breakdown(UUID.randomUUID()));

        assertNull(first.position());
        assertFalse(first.operations().get(0).parcelOnBoard());
        assertNotEquals(first.reference(), second.reference());

        var ofDelivery = incidents.list(new IncidentFilter(0, 20, null, delivery));
        assertEquals(List.of(second, first), ofDelivery.content());
        assertEquals(2, ofDelivery.totalElements());
        assertEquals(List.of(first),
                incidents.list(new IncidentFilter(1, 1, driver, null)).content());
        assertEquals(0, incidents.list(new IncidentFilter(0, 20, null, UUID.randomUUID()))
                .totalElements());

        assertEquals(first, incidents.detail(first.id()));
        assertEquals(first, incidents.detail(accountId, first.id()));
        assertEquals(List.of(second), incidents.list(accountId, 0, 1, delivery).content());
        assertEquals(0, incidents.list(accountId, 0, 1, UUID.randomUUID()).totalElements());
        assertThrows(DriverNotFoundException.class,
                () -> incidents.list("another-account", 0, 1, null));
        assertThrows(IncidentNotFoundException.class, () -> incidents.detail(UUID.randomUUID()));
    }

    @Test
    void shouldSaveOneIncidentForTwoSimultaneousReports() throws Exception {

        ReportIncident command = notCompliant(UUID.randomUUID());
        Future<Incident> second = whileUncommitted(
                () -> report.handle(accountId, command), command);

        assertEquals(incidents.detail(command.incidentId()), second.get(30, TimeUnit.SECONDS));
        assertEquals(1, messages().size());
    }

    @Test
    void shouldRefuseWhenTheCancellationWins() throws SQLException {

        Future<Incident> late = whileUncommitted(
                () -> assignments.cancel(delivery, now), notCompliant(UUID.randomUUID()));

        assertInstanceOf(MissionRemovedException.class, assertThrows(
                ExecutionException.class, () -> late.get(30, TimeUnit.SECONDS)).getCause());
        assertEquals(0, messages().size());
    }

    // The first change is not committed yet when the report starts.
    private Future<Incident> whileUncommitted(Runnable first, ReportIncident command) {
        return transactions.execute(status -> {
            first.run();
            Future<Incident> submitted = executor.submit(() -> report.handle(accountId, command));
            assertThrows(TimeoutException.class, () -> submitted.get(1, TimeUnit.SECONDS));
            return submitted;
        });
    }

    private List<JsonNode> messages() throws SQLException {
        return queue.messages(message -> "IncidentReported".equals(message.at("/type").asString(""))
                && isOurs(message));
    }

    private boolean isOurs(JsonNode message) {
        return delivery.toString().equals(message.at("/payload/deliveryId").asString(""))
                || driver.toString().equals(message.at("/payload/driverId").asString(""))
                || driver.toString().equals(message.at("/aggregate/id").asString(""));
    }
}
