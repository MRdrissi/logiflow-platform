package com.logiflow.driver.application.command;

import com.logiflow.driver.application.command.invitation.DriverInvitation;
import com.logiflow.driver.domain.command.UpdateDriver;
import com.logiflow.driver.domain.exception.account.IdentityServiceUnavailableException;
import com.logiflow.driver.domain.exception.driver.DriverNotFoundException;
import com.logiflow.driver.domain.exception.update.DriverVersionConflictException;
import com.logiflow.driver.domain.model.Depot;
import com.logiflow.driver.domain.model.Driver;
import com.logiflow.driver.domain.repository.DepotStore;
import com.logiflow.driver.domain.repository.DriverStore;
import com.logiflow.driver.domain.service.DriverAccounts;
import com.logiflow.driver.domain.service.DriverEvents;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionOperations;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;

@Service
public class UpdateDriverHandler {

    private static final Logger LOGGER = LoggerFactory.getLogger(UpdateDriverHandler.class);

    private final DepotStore depots;
    private final DriverStore drivers;
    private final DriverAccounts accounts;
    private final DriverEvents events;
    private final DriverInvitation invitation;
    private final TransactionOperations transactions;
    private final Clock clock;

    private record Change(Driver driver, boolean newInvitation) {
    }

    public UpdateDriverHandler(
            DepotStore depots, DriverStore drivers, DriverAccounts accounts, DriverEvents events,
            DriverInvitation invitation, TransactionOperations transactions, Clock clock
    ) {
        this.depots = depots;
        this.drivers = drivers;
        this.accounts = accounts;
        this.events = events;
        this.invitation = invitation;
        this.transactions = transactions;
        this.clock = clock;
    }

    public Driver handle(UpdateDriver command) {

        Depot depot = depots.find(command.depotCode())
                .orElseThrow(() -> new IllegalArgumentException("Unknown depot"));

        Change change = transactions.execute(status -> save(command, depot));

        return change.newInvitation() ? invite(change.driver()) : change.driver();
    }

    private Change save(UpdateDriver command, Depot depot) {

        Driver current = drivers.lock(command.driverId())
                .orElseThrow(DriverNotFoundException::new);

        if (current.version() != command.expectedVersion()) {
            throw new DriverVersionConflictException();
        }

        Instant now = clock.instant();
        Driver updated = current.update(command.identity(), depot, command.vehicle(), now);

        drivers.update(updated);

        Optional<String> accountId = drivers.findAccountId(updated.id());

        // Without an account the driver is not announced yet: DriverCreated will carry
        // the latest profile.
        if (accountId.isEmpty()) {
            return new Change(updated, false);
        }

        events.updated(updated, now);

        // Keycloak comes last: if it refuses, the profile and the message are rolled back.
        if (!current.identity().hasSameAccountData(updated.identity())) {
            accounts.updateAccount(accountId.get(), updated.identity());
        }

        boolean emailChanged =
                !current.identity().email().equals(updated.identity().email());

        return new Change(updated,
                emailChanged && updated.accountStatus().awaitsFirstAccess());
    }

    private Driver invite(Driver driver) {
        try {
            return invitation.send(driver);
        } catch (IdentityServiceUnavailableException unavailable) {
            // The profile stays PENDING: the administrator sends the invitation again.
            LOGGER.warn("Driver updated without invitation: driverId={}",
                    driver.id(), unavailable);
            return driver;
        }
    }
}
