package com.logiflow.driver.application.command;

import com.logiflow.driver.application.command.invitation.DriverInvitation;
import com.logiflow.driver.domain.command.UpdateDriver;
import com.logiflow.driver.domain.exception.account.IdentityServiceUnavailableException;
import com.logiflow.driver.domain.exception.driver.DriverNotFoundException;
import com.logiflow.driver.domain.exception.update.DriverVersionConflictException;
import com.logiflow.driver.domain.model.Driver;
import com.logiflow.driver.domain.model.enums.AccountStatus;
import com.logiflow.driver.domain.repository.DepotStore;
import com.logiflow.driver.domain.repository.DriverStore;
import com.logiflow.driver.domain.service.DriverAccounts;
import com.logiflow.driver.domain.service.DriverEvents;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionOperations;

import java.time.Clock;
import java.time.ZoneOffset;
import java.util.Optional;

import static com.logiflow.driver.DriverFixtures.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class UpdateDriverHandlerTest {

    private static final Driver.Identity NEW_PHONE =
            identity(IDENTITY.email(), "+212600000004");
    private static final Driver.Identity NEW_EMAIL =
            identity("new@example.com", IDENTITY.phoneNumber());

    private final DepotStore depots = mock(DepotStore.class);
    private final DriverStore drivers = mock(DriverStore.class);
    private final DriverAccounts accounts = mock(DriverAccounts.class);
    private final DriverEvents events = mock(DriverEvents.class);
    private final DriverInvitation invitation = mock(DriverInvitation.class);

    private final UpdateDriverHandler handler = new UpdateDriverHandler(
            depots, drivers, accounts, events, invitation,
            TransactionOperations.withoutTransaction(), Clock.fixed(NOW, ZoneOffset.UTC));

    @BeforeEach
    void prepare() {
        when(depots.find("RABAT")).thenReturn(Optional.of(RABAT));
        when(drivers.findAccountId(DRIVER_ID)).thenReturn(Optional.of("account-1"));
        stored(AccountStatus.ACTIVE);
    }

    private void stored(AccountStatus status) {
        when(drivers.lock(DRIVER_ID)).thenReturn(Optional.of(driver(status)));
    }

    @Test
    void savesAndPublishesWithoutKeycloakWhenTheAccountIsUnchanged() {

        Driver updated = handler.handle(update(NEW_PHONE));

        assertEquals(2, updated.version());
        verify(drivers).update(updated);
        verify(events).updated(updated, NOW);
        verifyNoInteractions(accounts, invitation);
    }

    @Test
    void updatesKeycloakLast() {

        handler.handle(update(NEW_EMAIL));

        var order = inOrder(drivers, events, accounts);
        order.verify(drivers).update(any());
        order.verify(events).updated(any(), any());
        order.verify(accounts).updateAccount("account-1", NEW_EMAIL);
        verifyNoInteractions(invitation);
    }

    @Test
    void invitesTheNewAddressBeforeTheFirstAccess() {
        stored(AccountStatus.SENT);
        when(invitation.send(any())).thenReturn(driver(AccountStatus.SENT));

        assertEquals(AccountStatus.SENT, handler.handle(update(NEW_EMAIL)).accountStatus());

        verify(accounts).updateAccount("account-1", NEW_EMAIL);
    }

    @Test
    void keepsTheUpdateWhenTheNewInvitationFails() {
        stored(AccountStatus.SENT);
        when(invitation.send(any()))
                .thenThrow(new IdentityServiceUnavailableException("SMTP"));

        Driver updated = handler.handle(update(NEW_EMAIL));

        assertEquals(AccountStatus.PENDING, updated.accountStatus());
        assertEquals("new@example.com", updated.identity().email());
    }

    @Test
    void savesADriverWithoutAccountWithoutPublishing() {
        stored(AccountStatus.PENDING);
        when(drivers.findAccountId(DRIVER_ID)).thenReturn(Optional.empty());

        handler.handle(update(NEW_EMAIL));

        verify(drivers).update(any());
        verifyNoInteractions(events, accounts, invitation);
    }

    @Test
    void refusesAnOldVersion() {

        UpdateDriver old = new UpdateDriver(DRIVER_ID, 2, NEW_PHONE, "RABAT", VEHICLE);

        assertThrows(DriverVersionConflictException.class, () -> handler.handle(old));

        verify(drivers, never()).update(any());
        verifyNoInteractions(events, accounts);
    }

    @Test
    void refusesAnUnknownDriverOrDepot() {

        when(drivers.lock(DRIVER_ID)).thenReturn(Optional.empty());

        assertThrows(DriverNotFoundException.class, () -> handler.handle(update(NEW_PHONE)));
        assertThrows(IllegalArgumentException.class, () -> handler.handle(
                new UpdateDriver(DRIVER_ID, 1, NEW_PHONE, "PARIS", VEHICLE)));
    }
}
