package com.logiflow.notification.config;

import com.logiflow.notification.application.NotificationCleanup;
import com.logiflow.notification.application.NotificationSending;
import com.logiflow.notification.domain.service.ChannelSender;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.FixedDelayTask;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;

import java.time.Duration;
import java.util.List;

// Each channel has its own task: a slow or failing provider never delays another channel.
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "logiflow.notifications.enabled", havingValue = "true")
class SchedulingConfig implements SchedulingConfigurer {

    private final NotificationSending sending;
    private final NotificationCleanup cleanup;
    private final List<ChannelSender> senders;
    private final Duration sendingInterval;
    private final Duration cleanupInterval;

    SchedulingConfig(
            NotificationSending sending, NotificationCleanup cleanup, List<ChannelSender> senders,
            @Value("${logiflow.notifications.sending-interval}") Duration sendingInterval,
            @Value("${logiflow.notifications.cleanup-interval}") Duration cleanupInterval
    ) {
        this.sending = sending;
        this.cleanup = cleanup;
        this.senders = senders;
        this.sendingInterval = sendingInterval;
        this.cleanupInterval = cleanupInterval;
    }

    @Override
    public void configureTasks(ScheduledTaskRegistrar registrar) {
        for (ChannelSender sender : senders) {
            registrar.addFixedDelayTask(new FixedDelayTask(
                    () -> sending.sendDue(sender), sendingInterval, sendingInterval));
        }
        registrar.addFixedDelayTask(new FixedDelayTask(
                cleanup::deleteOld, cleanupInterval, Duration.ofMinutes(1)));
    }
}
