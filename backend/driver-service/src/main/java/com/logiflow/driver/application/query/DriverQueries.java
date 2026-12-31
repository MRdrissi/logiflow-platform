package com.logiflow.driver.application.query;

import com.logiflow.driver.domain.exception.driver.DriverNotFoundException;
import com.logiflow.driver.domain.model.Driver;
import com.logiflow.driver.domain.model.activity.CurrentWork;
import com.logiflow.driver.domain.repository.DriverFilter;
import com.logiflow.driver.domain.repository.DriverStore;
import com.logiflow.driver.domain.repository.route.CurrentWorkStore;
import com.logiflow.driver.dto.DriverPage;
import com.logiflow.driver.dto.DriverView;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class DriverQueries {

    private final DriverStore drivers;
    private final CurrentWorkStore works;
    private final Clock clock;

    public DriverQueries(DriverStore drivers, CurrentWorkStore works, Clock clock) {
        this.drivers = drivers;
        this.works = works;
        this.clock = clock;
    }

    // The profile and the current work see the same Oracle snapshot.
    @Transactional(readOnly = true, isolation = Isolation.SERIALIZABLE)
    public DriverView detail(UUID id) {
        return withWork(List.of(
                drivers.find(id).orElseThrow(DriverNotFoundException::new))).get(0);
    }

    // The total and the page see the same Oracle snapshot, even during a creation.
    @Transactional(readOnly = true, isolation = Isolation.SERIALIZABLE)
    public DriverPage list(DriverFilter filter) {

        long total = drivers.count(filter);
        List<Driver> page = filter.offset() < total ? drivers.search(filter) : List.of();

        return DriverPage.of(withWork(page), filter, total);
    }

    private List<DriverView> withWork(List<Driver> page) {

        Map<UUID, CurrentWork> found = works.find(page.stream().map(Driver::id).toList(),
                LocalDate.now(clock.withZone(MissionQueries.LOCAL_ZONE)));

        return page.stream()
                .map(driver -> DriverView.from(driver, found.get(driver.id())))
                .toList();
    }
}
