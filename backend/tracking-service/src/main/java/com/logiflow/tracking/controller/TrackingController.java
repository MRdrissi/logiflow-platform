package com.logiflow.tracking.controller;

import com.logiflow.tracking.application.TrackingQueries;
import com.logiflow.tracking.domain.model.DeliveryTracking;
import com.logiflow.tracking.dto.view.TourView;

import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/tracking")
public class TrackingController {

    private static final SimpleGrantedAuthority ADMIN = new SimpleGrantedAuthority("ROLE_ADMIN");

    private final TrackingQueries queries;

    public TrackingController(TrackingQueries queries) {
        this.queries = queries;
    }

    @GetMapping("/drivers/{driverId}/tour")
    public TourView tour(@PathVariable UUID driverId) {
        return queries.tour(driverId);
    }

    @GetMapping("/deliveries/{deliveryId}")
    public DeliveryTracking delivery(@PathVariable UUID deliveryId, JwtAuthenticationToken authentication) {
        return queries.delivery(deliveryId, authentication.getToken().getSubject(),
                authentication.getAuthorities().contains(ADMIN));
    }
}
