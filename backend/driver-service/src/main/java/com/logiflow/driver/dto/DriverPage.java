package com.logiflow.driver.dto;

import com.logiflow.driver.domain.model.Driver;
import com.logiflow.driver.domain.repository.DriverFilter;

import java.util.List;

// Page body of the Driver Service contract, section 6.3.
public record DriverPage(
        List<DriverView> content,
        int page,
        int size,
        long totalElements,
        long totalPages
) {

    public static DriverPage of(List<Driver> drivers, DriverFilter filter, long total) {
        return new DriverPage(
                drivers.stream().map(DriverView::from).toList(),
                filter.page(),
                filter.size(),
                total,
                (total + filter.size() - 1) / filter.size());
    }
}
