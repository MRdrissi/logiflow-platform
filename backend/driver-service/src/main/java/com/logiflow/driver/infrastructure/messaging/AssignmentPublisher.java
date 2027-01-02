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
        publish("DeliveryReassignmentProposed", delivery, version, correlation,
                new Replacement(previousDriver, previousRoute, driver, route), now);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void propose(UUID delivery, UUID correlation, UUID driver, UUID route, Instant now) {
        publish("DeliveryAssignmentProposed", delivery, 1, correlation, new Proposal(driver, route), now);
    }

    // Only for the notifications: the delivery changes at the receipt of the parcel.
    @Transactional(propagation = Propagation.MANDATORY)
    public void transferPlanned(UUID delivery, int version, UUID correlation, UUID previousDriver,
                                UUID previousRoute, UUID driver, UUID route, Instant now) {
        publish("DeliveryTransferPlanned", delivery, version, correlation,
                new Replacement(previousDriver, previousRoute, driver, route), now);
    }

    // Only for the notifications: the search goes on.
    @Transactional(propagation = Propagation.MANDATORY)
    public void replacementNotFound(UUID delivery, int version, UUID correlation,
                                    UUID driver, UUID route, Instant now) {
        publish("DeliveryReplacementNotFound", delivery, version, correlation,
                new Proposal(driver, route), now);
    }

    private void publish(
            String type, UUID delivery, int version, UUID correlation, Object payload, Instant now
    ) {
        UUID messageId = UUID.randomUUID();
        var message = new MessageEnvelope(messageId, type, 1,
                new MessageEnvelope.Aggregate("Delivery", delivery, version), now, correlation, payload);
        jdbc.update(DriverEventPublisher.ENQUEUE, messageId.toString(), JSON.writeValueAsString(message));
    }
}
