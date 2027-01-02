package com.logiflow.tracking.infrastructure.messaging;

import com.logiflow.tracking.domain.model.Position;
import com.logiflow.tracking.domain.model.eta.Stop;
import com.logiflow.tracking.domain.model.eta.TourProgress.Arrival;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

// The message commits or rolls back with the positions.
@Component
public class TrackingEventPublisher {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    // ON_COMMIT keeps the enqueue in the current transaction.
    // Without exception_queue, Oracle never moves a rejected message to the exception queue.
    private static final String ENQUEUE = """
            DECLARE
                options DBMS_AQ.ENQUEUE_OPTIONS_T;
                properties DBMS_AQ.MESSAGE_PROPERTIES_T;
                queue_message_id RAW(16);
                content JSON;
            BEGIN
                options.visibility := DBMS_AQ.ON_COMMIT;
                properties.correlation := ?;
                properties.exception_queue := 'LOGIFLOW_MESSAGING.TRACKING_EVENTS_EQ';
                content := JSON(?);
                DBMS_AQ.ENQUEUE(
                    queue_name => 'LOGIFLOW_MESSAGING.TRACKING_EVENTS_Q',
                    enqueue_options => options,
                    message_properties => properties,
                    payload => content,
                    msgid => queue_message_id
                );
            END;
            """;

    private final JdbcTemplate jdbc;

    TrackingEventPublisher(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private record PositionPayload(UUID driverId, BigDecimal latitude, BigDecimal longitude, Instant measuredAt) {
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void positionRecorded(UUID tourId, int version, UUID driverId, Position position) {
        publish("DriverPositionRecorded", tourId, version, position.measuredAt(),
                new PositionPayload(driverId, position.latitude(), position.longitude(), position.measuredAt()));
    }

    private record DelayPayload(
            UUID deliveryId, UUID driverId, Stop.Type stop, int delayMinutes,
            Instant estimatedArrivalAt, Instant windowEndAt
    ) {
    }

    // For the notifications of EPIC-06: first alert, then each time the delay gets worse.
    @Transactional(propagation = Propagation.MANDATORY)
    public void delayForecast(
            UUID tourId, int version, UUID driverId, Arrival arrival, Instant windowEndAt, Instant now
    ) {
        publish("DeliveryDelayForecast", tourId, version, now, delay(driverId, arrival, windowEndAt));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void delayResolved(
            UUID tourId, int version, UUID driverId, Arrival arrival, Instant windowEndAt, Instant now
    ) {
        publish("DeliveryDelayResolved", tourId, version, now, delay(driverId, arrival, windowEndAt));
    }

    private static DelayPayload delay(UUID driverId, Arrival arrival, Instant windowEndAt) {
        return new DelayPayload(arrival.deliveryId(), driverId, arrival.type(), arrival.delayMinutes(),
                arrival.estimatedArrivalAt(), windowEndAt);
    }

    private void publish(String type, UUID tourId, int version, Instant at, Object payload) {
        UUID messageId = UUID.randomUUID();
        var message = new MessageEnvelope(messageId, type, 1,
                new MessageEnvelope.Aggregate("Tour", tourId, version), at, messageId, JSON.valueToTree(payload));
        jdbc.update(ENQUEUE, messageId.toString(), JSON.writeValueAsString(message));
    }
}
