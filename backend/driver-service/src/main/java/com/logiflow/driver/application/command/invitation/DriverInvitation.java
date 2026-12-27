package com.logiflow.driver.application.command.invitation;

import com.logiflow.driver.domain.exception.driver.DriverNotFoundException;
import com.logiflow.driver.domain.model.Driver;
import com.logiflow.driver.domain.repository.DriverStore;
import com.logiflow.driver.domain.service.DriverAccounts;
import com.logiflow.driver.domain.service.DriverEvents;

import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionOperations;

import java.time.Clock;
import java.util.UUID;

// Each step is saved separately: a new attempt continues where the last one stopped.
// No Oracle transaction stays open during the calls to Keycloak.
@Service
public class DriverInvitation {

    private final DriverStore drivers;
    private final DriverAccounts accounts;
    private final DriverEvents events;
    private final TransactionOperations transactions;
    private final Clock clock;

    public DriverInvitation(
            DriverStore drivers, DriverAccounts accounts, DriverEvents events,
            TransactionOperations transactions, Clock clock
    ) {
        this.drivers = drivers;
        this.accounts = accounts;
        this.events = events;
        this.transactions = transactions;
        this.clock = clock;
    }

    public Driver send(Driver driver) {

        String accountId = accounts.ensureAccount(driver);
        transactions.executeWithoutResult(status -> linkAccount(driver.id(), accountId));

        accounts.sendInvitation(accountId);
        drivers.markInvitationSent(driver.id());

        return drivers.find(driver.id())
                .orElseThrow(DriverNotFoundException::new);
    }

    // The driver is announced with the first account: before it, Keycloak can still
    // refuse the email and the profile can be deleted.
    private void linkAccount(UUID driverId, String accountId) {

        Driver current = drivers.lock(driverId)
                .orElseThrow(DriverNotFoundException::new);
        boolean firstAccount = drivers.findAccountId(driverId).isEmpty();

        drivers.linkAccount(driverId, accountId);

        if (firstAccount) {
            events.created(current, clock.instant());
        }
    }
}
