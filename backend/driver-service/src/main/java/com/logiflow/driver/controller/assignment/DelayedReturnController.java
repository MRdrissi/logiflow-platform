package com.logiflow.driver.controller.assignment;

import com.logiflow.driver.domain.model.assignment.DelayedReturn;
import com.logiflow.driver.domain.repository.assignment.DelayedReturnStore;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.util.List;

// SecurityConfig reserves this path for ADMIN.
@RestController
@RequestMapping("/api/drivers")
public class DelayedReturnController {

    private final DelayedReturnStore returns;
    private final Clock clock;

    public DelayedReturnController(DelayedReturnStore returns, Clock clock) {
        this.returns = returns;
        this.clock = clock;
    }

    @GetMapping("/delayed-returns")
    public List<DelayedReturn> list() {
        return returns.findAll(clock.instant());
    }
}
