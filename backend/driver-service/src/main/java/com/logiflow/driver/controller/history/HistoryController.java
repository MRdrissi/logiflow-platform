package com.logiflow.driver.controller.history;

import com.logiflow.driver.application.query.history.HistoryQueries;
import com.logiflow.driver.domain.model.history.HistoryDetail;
import com.logiflow.driver.domain.model.history.HistoryOutcome;
import com.logiflow.driver.domain.repository.history.HistoryFilter;
import com.logiflow.driver.dto.history.HistoryPage;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.UUID;

// The token alone identifies the driver.
@RestController
@RequestMapping("/api/drivers/me/history")
public class HistoryController {

    private final HistoryQueries history;

    public HistoryController(HistoryQueries history) {
        this.history = history;
    }

    @GetMapping
    public HistoryPage list(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String search,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) HistoryOutcome outcome,
            JwtAuthenticationToken authentication
    ) {
        return history.list(authentication.getToken().getSubject(),
                new HistoryFilter(page, size, search, from, to, outcome));
    }

    @GetMapping("/{deliveryId}")
    public HistoryDetail detail(
            @PathVariable UUID deliveryId, JwtAuthenticationToken authentication
    ) {
        return history.detail(authentication.getToken().getSubject(), deliveryId);
    }
}
