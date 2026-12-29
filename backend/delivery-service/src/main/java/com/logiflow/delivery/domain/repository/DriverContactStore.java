package com.logiflow.delivery.domain.repository;

import com.logiflow.delivery.domain.model.valueobjects.DriverContact;

import java.util.Optional;
import java.util.UUID;

public interface DriverContactStore {

    // Keeps the latest version only. An older or repeated version changes nothing.
    void save(DriverContact contact);

    Optional<UUID> findDriverId(String accountId);
}
