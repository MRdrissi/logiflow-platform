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
import java.util.Map;
import java.util.UUID;

import static com.logiflow.driver.DriverFixtures.MISSION;
import static java.util.UUID.randomUUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

// One delivery assigned to Omar, whose events are handled one by one.
abstract class DeliveryScenario {
    @Autowired AssignmentStore assignments;
    @Autowired BreakdownStore breakdowns;
    @Autowired DriverSelection selection;
    @Autowired DriverStore drivers;
    @Autowired MissionStore missions;
    @Autowired RouteStore routes;
    @Autowired CurrentWorkStore works;
    @Autowired TransferStore transfers;
    @Autowired DepotStore depots;
    @Autowired IncidentStore incidents;
    @Autowired DriverActivityHandler activity;
    @Autowired MissionEvents missionEvents;
    @Autowired UnassignedDeliveryStore unassigned;
    @Autowired TransactionOperations transactions;
    @Autowired JdbcTemplate jdbc;

    // The pickup window ends at 10:15 and the drop-off is planned from 10:45 to 11:15.
    static final Instant BREAKDOWN = Instant.parse("2027-01-11T10:20:00Z");
    static final Incident.Position HAY_RIAD =
            new Incident.Position(new BigDecimal("34.01"), new BigDecimal("-6.85"));

    final AssignmentPublisher publisher = mock(AssignmentPublisher.class);
    private final JsonMapper json = JsonMapper.builder().build();
    final UUID delivery = randomUUID();
    final String city = "TEST" + delivery.toString().substring(0, 10);
    UUID omar;

    @BeforeEach
    void setup() {
        jdbc.update("""
                INSERT INTO DEPOTS (CODE, NAME, CITY, LATITUDE, LONGITUDE)
                VALUES (?, 'Test depot', ?, 34.0209, -6.8416)
                """, city, city);
        omar = driver("Omar");
    }

    UUID driver(String name) {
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

    AssignmentProposer proposer(Instant now) {
        return new AssignmentProposer(assignments, selection, publisher, Clock.fixed(now, ZoneOffset.UTC));
    }

    void retryAt(Instant now) {
        new AssignmentRetry(assignments, breakdowns, proposer(now), transactions,
                Clock.fixed(now, ZoneOffset.UTC)).retryAll();
    }

    void handle(UUID id, String type, int version, Object body, Instant at) {
        var envelope = new DeliveryEnvelope(randomUUID(), type, 1,
                new DeliveryEnvelope.Aggregate("Delivery", id, version), at, randomUUID(),
                json.valueToTree(body));
        new DeliveryAssignmentHandler(assignments, proposer(at), activity, Clock.fixed(at, ZoneOffset.UTC))
                .handle(DeliveryEnvelope.parse(json.writeValueAsString(envelope)));
    }

    // Assigned to Omar, the only driver on shift, then acknowledged.
    Map<String, Object> assign(UUID id) {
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

    void execute(UUID id, Map<String, Object> assignment, String... types) {
        int version = 3;
        for (String type : types) {
            handle(id, type, version++, assignment, BREAKDOWN.minus(Duration.ofMinutes(10)));
        }
    }

    Mission mission(UUID driver) {
        return missions.find(driver, delivery).orElseThrow();
    }

    Route route(UUID driver) {
        return routes.find(driver, mission(driver).route().reference()).orElseThrow();
    }
}
