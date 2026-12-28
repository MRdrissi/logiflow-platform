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

    @Transactional(propagation = Propagation.MANDATORY)
    public void propose(UUID delivery, UUID correlation, UUID driver, UUID route, Instant now) {
        UUID messageId = UUID.randomUUID();
        var message = new MessageEnvelope(messageId, "DeliveryAssignmentProposed", 1,
                new MessageEnvelope.Aggregate("Delivery", delivery, 1), now, correlation,
                new Proposal(driver, route));
        jdbc.update(DriverEventPublisher.ENQUEUE, messageId.toString(), JSON.writeValueAsString(message));
    }
}
