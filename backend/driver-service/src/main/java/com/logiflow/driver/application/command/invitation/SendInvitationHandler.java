package com.logiflow.driver.application.command.invitation;

import com.logiflow.driver.domain.exception.account.AccountAlreadyActivatedException;
import com.logiflow.driver.domain.exception.driver.DriverNotFoundException;
import com.logiflow.driver.domain.model.Driver;
import com.logiflow.driver.domain.repository.DriverStore;

import org.springframework.stereotype.Service;

import java.util.UUID;

@Service
public class SendInvitationHandler {

    private final DriverStore drivers;
    private final DriverInvitation invitation;

    public SendInvitationHandler(DriverStore drivers, DriverInvitation invitation) {
        this.drivers = drivers;
        this.invitation = invitation;
    }

    public Driver handle(UUID driverId) {

        Driver driver = drivers.find(driverId)
                .orElseThrow(DriverNotFoundException::new);

        if (!driver.accountStatus().awaitsFirstAccess()) {
            throw new AccountAlreadyActivatedException();
        }

        return invitation.send(driver);
    }
}
