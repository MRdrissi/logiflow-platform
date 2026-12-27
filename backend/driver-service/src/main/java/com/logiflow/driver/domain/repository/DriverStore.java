package com.logiflow.driver.domain.repository;

import com.logiflow.driver.domain.model.Driver;

import java.util.Optional;
import java.util.UUID;

public interface DriverStore {

    void insert(Driver driver);

    Optional<Driver> find(UUID id);

    // Reserves the driver until the end of the current transaction.
    Optional<Driver> lock(UUID id);

    // Saves the profile and its account status. The caller holds the lock.
    void update(Driver driver);

    Optional<String> findAccountId(UUID id);

    // Remembers the Keycloak account, even if the email is not sent afterwards.
    void linkAccount(UUID id, String accountId);

    // Changes nothing once the driver has used the account.
    void markInvitationSent(UUID id);

    // Only for a profile that never got a Keycloak account.
    void deleteWithoutAccount(UUID id);
}
