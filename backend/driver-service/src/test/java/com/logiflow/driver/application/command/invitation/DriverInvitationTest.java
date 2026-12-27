package com.logiflow.driver.application.command.invitation;

import com.logiflow.driver.application.command.CreateDriverHandler;
import com.logiflow.driver.domain.exception.account.AccountAlreadyActivatedException;
import com.logiflow.driver.domain.exception.account.EmailAlreadyUsedException;
import com.logiflow.driver.domain.exception.account.IdentityServiceUnavailableException;
import com.logiflow.driver.domain.exception.driver.DriverNotFoundException;
import com.logiflow.driver.domain.model.Driver;
import com.logiflow.driver.domain.model.enums.AccountStatus;
import com.logiflow.driver.domain.repository.DepotStore;
import com.logiflow.driver.domain.repository.DriverStore;
import com.logiflow.driver.domain.service.DriverAccounts;
import com.logiflow.driver.domain.service.DriverEvents;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.transaction.support.TransactionOperations;

import java.time.Clock;
import java.time.ZoneOffset;
import java.util.Optional;

import static com.logiflow.driver.DriverFixtures.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class DriverInvitationTest {

    private final DepotStore depots = mock(DepotStore.class);
    private final DriverStore drivers = mock(DriverStore.class);
    private final DriverAccounts accounts = mock(DriverAccounts.class);

    private final DriverEvents events = mock(DriverEvents.class);
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);

    private final DriverInvitation invitation = new DriverInvitation(
            drivers, accounts, events, TransactionOperations.withoutTransaction(), clock);
    private final CreateDriverHandler create =
            new CreateDriverHandler(depots, drivers, invitation, clock);
    private final SendInvitationHandler invite =
            new SendInvitationHandler(drivers, invitation);

    @BeforeEach
    void prepare() {
        when(depots.find("RABAT")).thenReturn(Optional.of(RABAT));
        when(accounts.ensureAccount(any())).thenReturn("account-1");
        when(drivers.lock(any())).thenReturn(Optional.of(driver(AccountStatus.PENDING)));
    }

    @Test
    void createsTheProfileBeforeTheAccountAndTheEmail() {
        when(drivers.find(any())).thenReturn(Optional.of(driver(AccountStatus.SENT)));

        assertEquals(AccountStatus.SENT, create.handle(COMMAND).accountStatus());

        var order = inOrder(drivers, accounts);
        order.verify(drivers).insert(any());
        order.verify(accounts).ensureAccount(any());
        order.verify(drivers).linkAccount(any(), eq("account-1"));
        order.verify(accounts).sendInvitation("account-1");
        order.verify(drivers).markInvitationSent(any());
    }

    @Test
    void keepsThePendingProfileWhenTheEmailFails() {
        doThrow(new IdentityServiceUnavailableException("SMTP"))
                .when(accounts).sendInvitation(any());

        Driver driver = create.handle(COMMAND);

        assertEquals(AccountStatus.PENDING, driver.accountStatus());
        verify(drivers).linkAccount(driver.id(), "account-1");
        verify(events).created(any(), eq(NOW));
        verify(drivers, never()).markInvitationSent(any());
        verify(drivers, never()).deleteWithoutAccount(any());
    }

    @Test
    void removesTheProfileWhenKeycloakAlreadyKnowsTheEmail() {
        when(accounts.ensureAccount(any())).thenThrow(new EmailAlreadyUsedException());

        assertThrows(EmailAlreadyUsedException.class, () -> create.handle(COMMAND));

        verify(drivers).deleteWithoutAccount(any());
        verifyNoInteractions(events);
    }

    @Test
    void doesNotCallKeycloakWhenTheProfileIsRefused() {
        doThrow(new EmailAlreadyUsedException()).when(drivers).insert(any());

        assertThrows(EmailAlreadyUsedException.class, () -> create.handle(COMMAND));

        verifyNoInteractions(accounts);
        verify(drivers, never()).deleteWithoutAccount(any());
    }

    @ParameterizedTest
    @EnumSource(value = AccountStatus.class, names = {"PENDING", "SENT"})
    void sendsTheInvitationAgainWithoutAnotherEvent(AccountStatus status) {
        when(drivers.findAccountId(DRIVER_ID)).thenReturn(Optional.of("account-1"));
        when(drivers.find(DRIVER_ID)).thenReturn(Optional.of(driver(status)));

        invite.handle(DRIVER_ID);

        verify(accounts).sendInvitation("account-1");
        verifyNoInteractions(events);
    }

    @ParameterizedTest
    @EnumSource(value = AccountStatus.class, names = {"ACTIVE", "SUSPENDED"})
    void refusesToInviteAnActivatedAccount(AccountStatus status) {
        when(drivers.find(DRIVER_ID)).thenReturn(Optional.of(driver(status)));

        assertThrows(AccountAlreadyActivatedException.class, () -> invite.handle(DRIVER_ID));

        verifyNoInteractions(accounts);
    }

    @Test
    void refusesToInviteAnUnknownDriver() {
        when(drivers.find(DRIVER_ID)).thenReturn(Optional.empty());

        assertThrows(DriverNotFoundException.class, () -> invite.handle(DRIVER_ID));
    }
}
