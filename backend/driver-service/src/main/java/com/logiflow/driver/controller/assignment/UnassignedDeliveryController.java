package com.logiflow.driver.controller.assignment;

import com.logiflow.driver.domain.model.assignment.UnassignedDelivery;
import com.logiflow.driver.domain.repository.assignment.UnassignedDeliveryStore;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.util.List;

// SecurityConfig reserves this path for ADMIN.
@RestController
@RequestMapping("/api/drivers")
public class UnassignedDeliveryController {

    private final UnassignedDeliveryStore deliveries;
    private final Clock clock;

    public UnassignedDeliveryController(UnassignedDeliveryStore deliveries, Clock clock) {
        this.deliveries = deliveries;
        this.clock = clock;
    }

    @GetMapping("/unassigned-deliveries")
    public List<UnassignedDelivery> list() {
        return deliveries.findAll(clock.instant());
    }
}
