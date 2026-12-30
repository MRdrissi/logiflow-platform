package com.logiflow.driver.infrastructure.messaging;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.UUID;

@Component
public class AssignmentPublisher {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private final JdbcTemplate jdbc;

    public AssignmentPublisher(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private record Proposal(UUID driverId, UUID routeId) {}

    private record Replacement(UUID previousDriverId, UUID previousRouteId, UUID driverId, UUID routeId) {}

    // The version is the last one known here: the delivery service checks the previous
    // assignment, not this number.
    @Transactional(propagation = Propagation.MANDATORY)
    public void proposeReplacement(UUID delivery, int version, UUID correlation, UUID previousDriver,
                                   UUID previousRoute, UUID driver, UUID route, Instant now) {
        UUID messageId = UUID.randomUUID();
        var message = new MessageEnvelope(messageId, "DeliveryReassignmentProposed", 1,
                new MessageEnvelope.Aggregate("Delivery", delivery, version), now, correlation,
                new Replacement(previousDriver, previousRoute, driver, route));
        jdbc.update(DriverEventPublisher.ENQUEUE, messageId.toString(), JSON.writeValueAsString(message));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void propose(UUID delivery, UUID correlation, UUID driver, UUID route, Instant now) {
        UUID messageId = UUID.randomUUID();
        var message = new MessageEnvelope(messageId, "DeliveryAssignmentProposed", 1,
                new MessageEnvelope.Aggregate("Delivery", delivery, 1), now, correlation,
                new Proposal(driver, route));
        jdbc.update(DriverEventPublisher.ENQUEUE, messageId.toString(), JSON.writeValueAsString(message));
    }
}
