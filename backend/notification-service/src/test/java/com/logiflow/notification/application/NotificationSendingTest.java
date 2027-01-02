package com.logiflow.notification.application;

import com.logiflow.notification.domain.model.Channel;
import com.logiflow.notification.domain.model.Notification;
import com.logiflow.notification.domain.model.NotificationType;
import com.logiflow.notification.domain.model.RecipientRole;
import com.logiflow.notification.domain.service.ChannelSender;
import com.logiflow.notification.infrastructure.persistence.DriverAccountStore;
import com.logiflow.notification.infrastructure.persistence.NotificationStore;
import com.logiflow.notification.infrastructure.persistence.NotificationStore.Pending;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class NotificationSendingTest {

    private static final Instant NOW = Instant.parse("2027-01-11T10:20:00Z");

    private final NotificationStore notifications = mock(NotificationStore.class);
    private final DriverAccountStore accounts = mock(DriverAccountStore.class);
    private final ChannelSender push = mock(ChannelSender.class);
    private final NotificationSending sending = new NotificationSending(
            notifications, accounts, Clock.fixed(NOW, ZoneOffset.UTC));

    @BeforeEach
    void setup() {
        when(push.channel()).thenReturn(Channel.PUSH);
        when(notifications.claim(any(), any())).thenReturn(true);
    }

    private Pending pending(RecipientRole role, String recipient, int attempts) {
        return new Pending(UUID.randomUUID(), role, recipient, "Title", "Body", attempts);
    }

    private void due(Pending... pending) {
        when(notifications.due(Channel.PUSH, NOW)).thenReturn(List.of(pending));
    }

    @Test
    void theClientAndTheAccountOfTheDriverReceiveTheirNotification() {
        var client = pending(RecipientRole.CLIENT, "client", 0);
        var driver = pending(RecipientRole.DRIVER, "driver-id", 2);
        when(accounts.find("driver-id")).thenReturn(Optional.of("driver-account"));
        due(client, driver);

        sending.sendDue(push);

        verify(push).send("client", "Title", "Body");
        verify(push).send("driver-account", "Title", "Body");
        verify(notifications).sent(client.id(), 1, NOW);
        verify(notifications).sent(driver.id(), 3, NOW);
    }

    @Test
    void anotherInstanceMayHaveTakenTheNotification() {
        due(pending(RecipientRole.CLIENT, "client", 0));
        when(notifications.claim(any(), any())).thenReturn(false);
        sending.sendDue(push);
        verify(push, never()).send(any(), any(), any());
    }

    @Test
    void aFailureIsTriedAgainLaterAndDoesNotStopTheOthers() {
        var refused = pending(RecipientRole.CLIENT, "refused", 1);
        var accepted = pending(RecipientRole.CLIENT, "accepted", 0);
        due(refused, accepted);
        doThrow(new IllegalStateException("refused: Body")).when(push).send(eq("refused"), any(), any());

        sending.sendDue(push);

        // The message of the error may be personal: only its class is kept.
        verify(notifications).retryAt(refused.id(), 2, "IllegalStateException",
                NOW.plus(Duration.ofMinutes(4)), NOW);
        verify(notifications).sent(accepted.id(), 1, NOW);
    }

    @Test
    void theProfileOfTheDriverMayArriveLater() {
        var pending = pending(RecipientRole.DRIVER, "unknown", 0);
        due(pending);
        when(accounts.find(anyString())).thenReturn(Optional.empty());
        sending.sendDue(push);
        verify(push, never()).send(any(), any(), any());
        verify(notifications).retryAt(pending.id(), 1, "RECIPIENT_UNKNOWN",
                NOW.plus(Duration.ofMinutes(1)), NOW);
    }

    @Test
    void theFifthFailureIsDefinitiveAndTheAdministratorsGetOneAlertPerHour() {
        var first = pending(RecipientRole.CLIENT, "first", 4);
        var second = pending(RecipientRole.CLIENT, "second", 4);
        due(first, second);
        doThrow(new IllegalStateException()).when(push).send(any(), any(), any());

        sending.sendDue(push);

        var alerts = ArgumentCaptor.forClass(Notification.class);
        verify(notifications, times(2)).failed(any(), eq(5), eq("IllegalStateException"), alerts.capture(), eq(NOW));
        verify(notifications, never()).retryAt(any(), anyInt(), any(), any(), any());
        assertEquals(1, alerts.getAllValues().stream().distinct().count());
        assertEquals(NotificationType.SENDING_FAILED, alerts.getValue().type());
        assertEquals("SENDING_FAILED:PUSH:2027-01-11T10:00:00Z", alerts.getValue().deduplicationKey());
    }
}
