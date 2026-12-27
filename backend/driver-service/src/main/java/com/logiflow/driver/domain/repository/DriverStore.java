package com.logiflow.driver.domain.repository;

import com.logiflow.driver.domain.model.Driver;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface DriverStore {

    void insert(Driver driver);

    Optional<Driver> find(UUID id);

    Optional<Driver> findByAccount(String accountId);

    long count(DriverFilter filter);

    // One page, ordered by last name, first name, then ID.
    List<Driver> search(DriverFilter filter);

    // Reserves the driver until the end of the current transaction.
    Optional<Driver> lock(UUID id);

    // Saves the profile, its account status and the shift. The caller holds the lock.
    void update(Driver driver);

    Optional<String> findAccountId(UUID id);

    // Remembers the Keycloak account, even if the email is not sent afterwards.
    void linkAccount(UUID id, String accountId);

    // Changes nothing once the driver has used the account.
    void markInvitationSent(UUID id);

    // Changes only an account that was never used.
    void activate(String accountId);

    // Only for a profile that never got a Keycloak account.
    void deleteWithoutAccount(UUID id);
}
