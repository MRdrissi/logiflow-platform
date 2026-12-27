package com.logiflow.driver.application.command;

import com.logiflow.driver.domain.exception.driver.DriverNotFoundException;
import com.logiflow.driver.domain.model.Driver;
import com.logiflow.driver.domain.repository.DriverStore;

import org.springframework.stereotype.Service;

// The first access of the driver activates the account: contract, section 4.
@Service
public class OpenProfileHandler {

    private final DriverStore drivers;

    public OpenProfileHandler(DriverStore drivers) {
        this.drivers = drivers;
    }

    public Driver handle(String accountId) {

        drivers.activate(accountId);

        return drivers.findByAccount(accountId)
                .orElseThrow(DriverNotFoundException::new);
    }
}
