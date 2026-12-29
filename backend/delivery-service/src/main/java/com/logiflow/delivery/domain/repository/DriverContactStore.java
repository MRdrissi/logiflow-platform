package com.logiflow.delivery.domain.repository;

import com.logiflow.delivery.domain.model.valueobjects.DriverContact;

public interface DriverContactStore {

    // Keeps the latest version only. An older or repeated version changes nothing.
    void save(DriverContact contact);
}
