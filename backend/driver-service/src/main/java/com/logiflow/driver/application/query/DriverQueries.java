package com.logiflow.driver.application.query;

import com.logiflow.driver.domain.exception.driver.DriverNotFoundException;
import com.logiflow.driver.domain.model.Driver;
import com.logiflow.driver.domain.repository.DriverFilter;
import com.logiflow.driver.domain.repository.DriverStore;
import com.logiflow.driver.dto.DriverPage;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
public class DriverQueries {

    private final DriverStore drivers;

    public DriverQueries(DriverStore drivers) {
        this.drivers = drivers;
    }

    public Driver detail(UUID id) {
        return drivers.find(id).orElseThrow(DriverNotFoundException::new);
    }

    // The total and the page see the same Oracle snapshot, even during a creation.
    @Transactional(readOnly = true, isolation = Isolation.SERIALIZABLE)
    public DriverPage list(DriverFilter filter) {

        long total = drivers.count(filter);
        List<Driver> page = filter.offset() < total ? drivers.search(filter) : List.of();

        return DriverPage.of(page, filter, total);
    }
}
