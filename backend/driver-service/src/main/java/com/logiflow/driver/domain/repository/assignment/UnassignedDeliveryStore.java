package com.logiflow.driver.domain.repository.assignment;

import com.logiflow.driver.domain.model.assignment.UnassignedDelivery;

import java.time.Instant;
import java.util.List;

public interface UnassignedDeliveryStore {

    // The earliest pickup first, at most 100. A missed pickup stays for seven days.
    List<UnassignedDelivery> findAll(Instant now);
}
