package com.logiflow.driver.infrastructure.messaging;

import com.logiflow.driver.domain.model.Driver;
import com.logiflow.driver.domain.model.incident.Incident;
import com.logiflow.driver.domain.model.transfer.Receipt;
import com.logiflow.driver.domain.service.DriverEvents;
import com.logiflow.driver.domain.service.IncidentEvents;
import com.logiflow.driver.domain.service.MissionEvents;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

// The message commits or rolls back with the driver, the mission or the incident.
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class DriverEventPublisher implements DriverEvents, MissionEvents, IncidentEvents {

    // ON_COMMIT keeps the enqueue in the current transaction.
    // The correlation property identifies the message when inspecting a queue.
    // Without exception_queue, Oracle never moves a rejected message to the exception queue.
    public static final String ENQUEUE = """
            DECLARE
                options DBMS_AQ.ENQUEUE_OPTIONS_T;
                properties DBMS_AQ.MESSAGE_PROPERTIES_T;
                queue_message_id RAW(16);
                content JSON;
            BEGIN
                options.visibility := DBMS_AQ.ON_COMMIT;
                properties.correlation := ?;
                properties.exception_queue := 'LOGIFLOW_MESSAGING.DRIVER_EVENTS_EQ';
                content := JSON(?);
                DBMS_AQ.ENQUEUE(
                    queue_name => 'LOGIFLOW_MESSAGING.DRIVER_EVENTS_Q',
                    enqueue_options => options,
                    message_properties => properties,
                    payload => content,
                    msgid => queue_message_id
                );
            END;
            """;

    private static final String SELECT_ACCOUNT =
            "SELECT ACCOUNT_ID FROM DRIVERS WHERE DRIVER_ID = ?";

    private final JdbcTemplate jdbcTemplate;
    private final DriverMessageSerializer serializer;

    DriverEventPublisher(JdbcTemplate jdbcTemplate, DriverMessageSerializer serializer) {
        this.jdbcTemplate = jdbcTemplate;
        this.serializer = serializer;
    }

    @Override
    public void created(Driver driver, Instant occurredAt) {
        publish("DriverCreated", driver, occurredAt);
    }

    @Override
    public void updated(Driver driver, Instant occurredAt) {
        publish("DriverUpdated", driver, occurredAt);
    }

    @Override
    public void availabilityChanged(Driver driver, Instant occurredAt) {
        publish("DriverAvailabilityChanged", driver, occurredAt);
    }

    @Override
    public void acknowledged(
            UUID missionId, UUID deliveryId, UUID driverId, Instant acknowledgedAt
    ) {
        UUID messageId = UUID.randomUUID();

        enqueue(messageId, serializer.serializeAcknowledgement(
                messageId, missionId, deliveryId, driverId, acknowledgedAt));
    }

    @Override
    public void pickupRequested(
            UUID missionId, UUID deliveryId, UUID driverId, UUID routeId, Instant requestedAt
    ) {
        UUID messageId = UUID.randomUUID();

        enqueue(messageId, serializer.serializePickupRequest(
                messageId, missionId, deliveryId, driverId, routeId, requestedAt));
    }

    @Override
    public void dropOffRequested(
            UUID missionId, UUID deliveryId, UUID driverId, UUID routeId, Instant requestedAt
    ) {
        UUID messageId = UUID.randomUUID();

        enqueue(messageId, serializer.serializeDropOffRequest(
                messageId, missionId, deliveryId, driverId, routeId, requestedAt));
    }

    @Override
    public void transferConfirmed(UUID deliveryId, Receipt receipt, Instant receivedAt) {
        UUID messageId = UUID.randomUUID();

        enqueue(messageId, serializer.serializeTransfer(
                messageId, deliveryId, receipt, receivedAt));
    }

    @Override
    public void attemptsExhausted(
            UUID missionId, UUID deliveryId, UUID driverId, UUID routeId, Instant occurredAt
    ) {
        UUID messageId = UUID.randomUUID();

        enqueue(messageId, serializer.serializeExhaustion(
                messageId, missionId, deliveryId, driverId, routeId, occurredAt));
    }

    @Override
    public void returnRequested(
            UUID missionId, UUID deliveryId, UUID driverId, UUID routeId, Instant requestedAt
    ) {
        UUID messageId = UUID.randomUUID();

        enqueue(messageId, serializer.serializeReturnRequest(
                messageId, missionId, deliveryId, driverId, routeId, requestedAt));
    }

    @Override
    public void reported(Incident incident) {
        UUID messageId = UUID.randomUUID();

        enqueue(messageId, serializer.serializeIncident(messageId, incident));
    }

    private void publish(String type, Driver driver, Instant occurredAt) {

        UUID messageId = UUID.randomUUID();
        String accountId = jdbcTemplate.queryForObject(
                SELECT_ACCOUNT, String.class, driver.id().toString());

        enqueue(messageId, serializer.serialize(
                messageId, type, driver, accountId, occurredAt));
    }

    private void enqueue(UUID messageId, String message) {
        jdbcTemplate.update(ENQUEUE, messageId.toString(), message);
    }
}
