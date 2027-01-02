package com.logiflow.notification.application;

import com.logiflow.notification.domain.model.Channel;
import com.logiflow.notification.domain.model.Notification;
import com.logiflow.notification.domain.model.NotificationType;
import com.logiflow.notification.domain.model.RecipientRole;
import com.logiflow.notification.domain.service.ChannelSender;
import com.logiflow.notification.domain.service.RetryPolicy;
import com.logiflow.notification.infrastructure.persistence.DriverAccountStore;
import com.logiflow.notification.infrastructure.persistence.NotificationStore;
import com.logiflow.notification.infrastructure.persistence.NotificationStore.Pending;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Locale;

// Sends the notifications of one channel. No transaction is open during a sending.
@Component
public class NotificationSending {

    private static final Logger LOG = LoggerFactory.getLogger(NotificationSending.class);

    private final NotificationStore notifications;
    private final DriverAccountStore accounts;
    private final Clock clock;

    public NotificationSending(
            NotificationStore notifications, DriverAccountStore accounts, Clock clock
    ) {
        this.notifications = notifications;
        this.accounts = accounts;
        this.clock = clock;
    }

    public void sendDue(ChannelSender sender) {
        for (Pending pending : notifications.due(sender.channel(), clock.instant())) {
            if (notifications.claim(pending, clock.instant())) send(sender, pending);
        }
    }

    private void send(ChannelSender sender, Pending pending) {

        int attempt = pending.attempts() + 1;
        String account = account(pending);

        if (account == null) {
            fail(sender.channel(), pending, attempt, "RECIPIENT_UNKNOWN");
            return;
        }

        try {
            sender.send(account, pending.title(), pending.body());
        } catch (RuntimeException exception) {
            // The message of the exception may quote the content or the recipient.
            fail(sender.channel(), pending, attempt, exception.getClass().getSimpleName());
            return;
        }

        notifications.sent(pending.id(), attempt, clock.instant());
        LOG.info("Notification sent: notificationId={}, channel={}, attempt={}",
                pending.id(), sender.channel(), attempt);
    }

    // The profile of a driver comes from another queue and may arrive after the mission.
    private String account(Pending pending) {
        return pending.recipientRole() == RecipientRole.DRIVER
                ? accounts.find(pending.recipientId()).orElse(null) : pending.recipientId();
    }

    private void fail(Channel channel, Pending pending, int attempt, String errorCode) {

        Instant now = clock.instant();
        String code = errorCode.substring(0, Math.min(50, errorCode.length()));
        var delay = RetryPolicy.delayAfter(attempt);

        LOG.warn("Notification not sent: notificationId={}, channel={}, attempt={}, error={}, definitive={}",
                pending.id(), channel, attempt, code, delay.isEmpty());

        if (delay.isPresent()) {
            notifications.retryAt(pending.id(), attempt, code, now.plus(delay.get()), now);
        } else {
            notifications.failed(pending.id(), attempt, code, alert(channel, now), now);
        }
    }

    // One alert for each channel and hour: an outage concerns many notifications.
    private static Notification alert(Channel channel, Instant now) {
        var type = NotificationType.SENDING_FAILED;
        return new Notification(type + ":" + channel + ":" + now.truncatedTo(ChronoUnit.HOURS),
                type, null, null, type.body(channel.name().toLowerCase(Locale.ROOT)));
    }
}
