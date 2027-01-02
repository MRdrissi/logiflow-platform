package com.logiflow.driver.integration.assignment;

import com.logiflow.driver.application.command.incident.ReportIncidentHandler;
import com.logiflow.driver.application.command.mission.StartPickupHandler;
import com.logiflow.driver.application.command.shift.DriverActivityHandler;
import com.logiflow.driver.domain.command.ReportIncident;
import com.logiflow.driver.domain.exception.route.StopNotNextException;
import com.logiflow.driver.domain.model.Driver;
import com.logiflow.driver.domain.model.Vehicle;
import com.logiflow.driver.domain.model.assignment.UnassignedDelivery;
import com.logiflow.driver.domain.model.enums.Availability;
import com.logiflow.driver.domain.model.enums.VehicleType;
import com.logiflow.driver.domain.model.incident.Incident;
import com.logiflow.driver.domain.model.incident.IncidentReason;
import com.logiflow.driver.domain.model.incident.IncidentScope;
import com.logiflow.driver.domain.model.incident.IncidentStepType;
import com.logiflow.driver.domain.model.mission.Mission;
import com.logiflow.driver.domain.model.mission.MissionStatus;
import com.logiflow.driver.domain.model.route.Route;
import com.logiflow.driver.domain.model.route.StopType;
import com.logiflow.driver.domain.repository.DepotStore;
import com.logiflow.driver.domain.repository.DriverStore;
import com.logiflow.driver.domain.repository.assignment.UnassignedDeliveryStore;
import com.logiflow.driver.domain.repository.incident.IncidentStore;
import com.logiflow.driver.domain.repository.mission.MissionStore;
import com.logiflow.driver.domain.repository.route.CurrentWorkStore;
import com.logiflow.driver.domain.repository.route.RouteStore;
import com.logiflow.driver.domain.repository.transfer.TransferStore;
import com.logiflow.driver.domain.service.IncidentEvents;
import com.logiflow.driver.domain.service.MissionEvents;
import com.logiflow.driver.domain.service.assignment.DriverSelection;
import com.logiflow.driver.infrastructure.messaging.AssignmentPublisher;
import com.logiflow.driver.infrastructure.messaging.DeliveryEnvelope;
import com.logiflow.driver.infrastructure.messaging.assignment.AssignmentProposer;
import com.logiflow.driver.infrastructure.messaging.assignment.AssignmentRetry;
import com.logiflow.driver.infrastructure.messaging.consumer.DeliveryAssignmentHandler;
import com.logiflow.driver.infrastructure.persistence.AssignmentStore;
import com.logiflow.driver.infrastructure.persistence.BreakdownStore;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionOperations;

import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static com.logiflow.driver.DriverFixtures.MISSION;
import static java.util.UUID.randomUUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

// One delivery assigned to Omar, whose events are handled one by one.
public abstract class DeliveryScenario {
    @Autowired protected AssignmentStore assignments;
    @Autowired protected BreakdownStore breakdowns;
    @Autowired protected DriverSelection selection;
    @Autowired protected DriverStore drivers;
    @Autowired protected MissionStore missions;
    @Autowired protected RouteStore routes;
    @Autowired protected CurrentWorkStore works;
    @Autowired protected TransferStore transfers;
    @Autowired protected DepotStore depots;
    @Autowired protected IncidentStore incidents;
    @Autowired protected DriverActivityHandler activity;
    @Autowired protected MissionEvents missionEvents;
    @Autowired protected UnassignedDeliveryStore unassigned;
    @Autowired protected TransactionOperations transactions;
    @Autowired protected JdbcTemplate jdbc;

    // The pickup window ends at 10:15 and the drop-off is planned from 10:45 to 11:15.
    protected static final Instant BREAKDOWN = Instant.parse("2027-01-11T10:20:00Z");
    protected static final Incident.Position HAY_RIAD =
            new Incident.Position(new BigDecimal("34.01"), new BigDecimal("-6.85"));

    protected final AssignmentPublisher publisher = mock(AssignmentPublisher.class);
    // What the handled events publish.
    protected final MissionEvents published = mock(MissionEvents.class);
    private final JsonMapper json = JsonMapper.builder().build();
    protected final UUID delivery = randomUUID();
    protected final String city = "TEST" + delivery.toString().substring(0, 10);
    protected UUID omar;

    @BeforeEach
    protected void setup() {
        jdbc.update("""
                INSERT INTO DEPOTS (CODE, NAME, CITY, LATITUDE, LONGITUDE)
                VALUES (?, 'Test depot', ?, 34.0209, -6.8416)
                """, city, city);
        omar = transactions.execute(status -> driver("Omar"));
    }

    protected UUID driver(String name) {
        var id = randomUUID();
        var key = id.toString().substring(0, 13);
        drivers.insert(Driver.create(id, new Driver.Identity(name, "Test", key + "@example.com",
                "+212600000003"), depots.find(city).orElseThrow(),
                new Vehicle(VehicleType.CAR, "Renault", "Kangoo", key), BREAKDOWN));
        drivers.linkAccount(id, id.toString());
        drivers.activate(id.toString());
        drivers.update(drivers.lock(id).orElseThrow().startShift(BREAKDOWN));
        return id;
    }

    protected AssignmentProposer proposer(Instant now) {
        return new AssignmentProposer(assignments, selection, publisher, Clock.fixed(now, ZoneOffset.UTC));
    }

    protected void retryAt(Instant now) {
        new AssignmentRetry(assignments, breakdowns, proposer(now), transactions,
                Clock.fixed(now, ZoneOffset.UTC)).retryAll();
    }

    protected void handle(UUID id, String type, int version, Object body, Instant at) {
        var envelope = new DeliveryEnvelope(randomUUID(), type, 1,
                new DeliveryEnvelope.Aggregate("Delivery", id, version), at, randomUUID(),
                json.valueToTree(body));
        new DeliveryAssignmentHandler(assignments, proposer(at), activity, published, Clock.fixed(at, ZoneOffset.UTC))
                .handle(DeliveryEnvelope.parse(json.writeValueAsString(envelope)));
    }

    // Assigned to Omar, the only driver on shift, then acknowledged.
    protected Map<String, Object> assign(UUID id) {
        var morning = BREAKDOWN.minus(Duration.ofHours(2));
        clearInvocations(publisher);
        handle(id, "DeliveryCreated", 1, Map.of("reference", "LF-" + id.toString().substring(0, 8),
                "pickup", Map.of("address", Map.of("city", city, "street", "Street", "countryCode", "MA",
                        "latitude", 34.016, "longitude", -6.835), "timeWindow", MISSION.pickup().timeWindow()),
                "destination", MISSION.destination(),
                "parcel", Map.of("lengthCm", 32, "widthCm", 24, "heightCm", 2, "fragile", false,
                        "weightKg", 0.5, "category", "DOCUMENTS")), morning);
        var route = ArgumentCaptor.forClass(UUID.class);
        verify(publisher).propose(eq(id), any(), eq(omar), route.capture(), any());
        Map<String, Object> assignment = Map.of("driverId", omar, "routeId", route.getValue());
        handle(id, "DeliveryAssigned", 2, assignment, morning);
        missions.acknowledge(omar, id, morning);
        clearInvocations(publisher);
        return assignment;
    }

    protected void execute(UUID id, Map<String, Object> assignment, String... types) {
        int version = 3;
        for (String type : types) {
            handle(id, type, version++, assignment, BREAKDOWN.minus(Duration.ofMinutes(10)));
        }
    }

    // Omar reports, then the delivery service answers with the failed attempt.
    protected Incident absent(Map<String, Object> assignment, String operation, int attempt, int version, Instant at) {
        var incident = report("DROP_OFF".equals(operation)
                ? IncidentReason.RECIPIENT_UNAVAILABLE : IncidentReason.SENDER_UNAVAILABLE, at);
        var body = new HashMap<>(assignment);
        body.put("operation", operation);
        body.put("attempt", attempt);
        handle(delivery, "DeliveryAttemptFailed", version, body, at);
        return incidents.find(incident).orElseThrow();
    }

    protected UUID report(IncidentReason reason, Instant at) {
        return report(omar, reason, at);
    }

    protected UUID report(UUID driver, IncidentReason reason, Instant at) {
        UUID key = randomUUID();
        new ReportIncidentHandler(drivers, missions, routes, incidents, mock(IncidentEvents.class), activity,
                transactions, Clock.fixed(at, ZoneOffset.UTC)).handle(driver.toString(),
                new ReportIncident(key, IncidentScope.DELIVERY, reason, null, delivery));
        return key;
    }

    protected Mission mission(UUID driver) {
        return missions.find(driver, delivery).orElseThrow();
    }

    protected Route route(UUID driver) {
        return routes.find(driver, mission(driver).route().reference()).orElseThrow();
    }

    // The position is the last one received from the tracking service. Null without any.
    protected void breakDown(UUID driver, Incident.Position position) {
        if (position != null) {
            jdbc.update("""
                    INSERT INTO DRIVER_POSITIONS (DRIVER_ID, LATITUDE, LONGITUDE, MEASURED_AT) VALUES (?, ?, ?, ?)
                    """, driver.toString(), position.latitude(), position.longitude(),
                    BREAKDOWN.atOffset(ZoneOffset.UTC));
        }
        new ReportIncidentHandler(drivers, missions, routes, incidents, mock(IncidentEvents.class), activity,
                transactions, Clock.fixed(BREAKDOWN, ZoneOffset.UTC)).handle(driver.toString(),
                new ReportIncident(randomUUID(), IncidentScope.ROUTE, IncidentReason.VEHICLE_BREAKDOWN,
                        null, null));
    }

    protected List<Incident.Step> timeline() {
        String id = jdbc.queryForObject("SELECT INCIDENT_ID FROM INCIDENTS WHERE DRIVER_ID = ?",
                String.class, omar.toString());
        return incidents.find(UUID.fromString(id)).orElseThrow().timeline();
    }

    protected void collect() {
        execute(delivery, assign(delivery),
                "DeliveryPickupStarted", "DeliveryPickupReached", "DeliveryCollected");
    }

    protected void interrupt(int version, Instant at) {
        var routeId = jdbc.queryForObject("SELECT ROUTE_ID FROM ROUTES WHERE DRIVER_ID = ?",
                String.class, omar.toString());
        handle(delivery, "DeliveryInterrupted", version, Map.of("driverId", omar, "routeId", routeId), at);
    }
}
