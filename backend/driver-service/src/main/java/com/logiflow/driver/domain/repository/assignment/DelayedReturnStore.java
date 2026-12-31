package com.logiflow.driver.domain.repository.assignment;

import com.logiflow.driver.domain.model.assignment.DelayedReturn;

import java.time.Instant;
import java.util.List;

public interface DelayedReturnStore {

    // Two failed attempts, or a parcel still on board after the day of the failure.
    // The oldest first.
    List<DelayedReturn> findAll(Instant now);
}
