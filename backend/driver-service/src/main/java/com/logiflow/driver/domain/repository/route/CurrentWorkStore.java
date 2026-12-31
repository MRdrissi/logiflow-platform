package com.logiflow.driver.domain.repository.route;

import com.logiflow.driver.domain.model.activity.CurrentWork;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public interface CurrentWorkStore {

    // One entry per requested driver, even without any work.
    Map<UUID, CurrentWork> find(List<UUID> driverIds, LocalDate today);
}
