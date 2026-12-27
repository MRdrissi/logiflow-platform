package com.logiflow.driver.application.command;

import com.logiflow.driver.domain.exception.driver.DriverNotFoundException;
import com.logiflow.driver.domain.model.Driver;
import com.logiflow.driver.domain.repository.DriverStore;
import com.logiflow.driver.domain.service.DriverAccounts;

import org.springframework.stereotype.Service;

// Each step is saved separately: a new attempt continues where the last one stopped.
// No Oracle transaction stays open during the calls to Keycloak.
@Service
public class DriverInvitation {

    private final DriverStore drivers;
    private final DriverAccounts accounts;

    public DriverInvitation(DriverStore drivers, DriverAccounts accounts) {
        this.drivers = drivers;
        this.accounts = accounts;
    }

    public Driver send(Driver driver) {

        String accountId = accounts.ensureAccount(driver);
        drivers.linkAccount(driver.id(), accountId);

        accounts.sendInvitation(accountId);
        drivers.markInvitationSent(driver.id());

        return drivers.find(driver.id())
                .orElseThrow(DriverNotFoundException::new);
    }
}
