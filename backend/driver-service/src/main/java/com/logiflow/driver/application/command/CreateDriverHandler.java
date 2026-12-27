package com.logiflow.driver.application.command;

import com.logiflow.driver.application.command.invitation.DriverInvitation;
import com.logiflow.driver.domain.command.CreateDriver;
import com.logiflow.driver.domain.exception.account.EmailAlreadyUsedException;
import com.logiflow.driver.domain.exception.account.IdentityServiceUnavailableException;
import com.logiflow.driver.domain.model.Depot;
import com.logiflow.driver.domain.model.Driver;
import com.logiflow.driver.domain.repository.DepotStore;
import com.logiflow.driver.domain.repository.DriverStore;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.UUID;

@Service
public class CreateDriverHandler {

    private static final Logger LOGGER = LoggerFactory.getLogger(CreateDriverHandler.class);

    private final DepotStore depots;
    private final DriverStore drivers;
    private final DriverInvitation invitation;
    private final Clock clock;

    public CreateDriverHandler(
            DepotStore depots, DriverStore drivers, DriverInvitation invitation, Clock clock
    ) {
        this.depots = depots;
        this.drivers = drivers;
        this.invitation = invitation;
        this.clock = clock;
    }

    public Driver handle(CreateDriver command) {

        Depot depot = depots.find(command.depotCode())
                .orElseThrow(() -> new IllegalArgumentException("Unknown depot"));

        Driver driver = Driver.create(UUID.randomUUID(),
                command.identity(), depot, command.vehicle(), clock.instant());

        drivers.insert(driver);

        try {
            return invitation.send(driver);
        } catch (EmailAlreadyUsedException conflict) {
            drivers.deleteWithoutAccount(driver.id());
            throw conflict;
        } catch (IdentityServiceUnavailableException unavailable) {
            // The profile stays PENDING: the administrator sends the invitation again.
            LOGGER.warn("Driver saved without invitation: driverId={}", driver.id(), unavailable);
            return driver;
        }
    }
}
