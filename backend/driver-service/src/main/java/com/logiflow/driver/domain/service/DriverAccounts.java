package com.logiflow.driver.domain.service;

import com.logiflow.driver.domain.model.Driver;

// Accounts owned by Keycloak.
public interface DriverAccounts {

    // Returns the account of this driver with the DRIVER role, creating it if needed.
    String ensureAccount(Driver driver);

    void sendInvitation(String accountId);
}
