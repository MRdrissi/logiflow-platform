package com.logiflow.notification.application;

import com.logiflow.notification.infrastructure.persistence.NotificationStore;
import com.logiflow.notification.infrastructure.persistence.TrackedDeliveryStore;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;

@Component
public class NotificationCleanup {

    private static final Logger LOG = LoggerFactory.getLogger(NotificationCleanup.class);
    static final Duration RETENTION = Duration.ofDays(90);
    static final Duration UNKNOWN_DELIVERY_RETENTION = Duration.ofDays(7);

    private final NotificationStore notifications;
    private final TrackedDeliveryStore deliveries;
    private final Clock clock;

    public NotificationCleanup(
            NotificationStore notifications, TrackedDeliveryStore deliveries, Clock clock
    ) {
        this.notifications = notifications;
        this.deliveries = deliveries;
        this.clock = clock;
    }

    // The IDs of the processed messages stay: an old message must never notify again.
    @Transactional
    public void deleteOld() {
        var now = clock.instant();
        int deleted = notifications.deleteOlderThan(now.minus(RETENTION));
        int forgotten = deliveries.deleteOlderThan(
                now.minus(RETENTION), now.minus(UNKNOWN_DELIVERY_RETENTION));
        LOG.info("Old data deleted: notifications={}, deliveries={}", deleted, forgotten);
    }
}
