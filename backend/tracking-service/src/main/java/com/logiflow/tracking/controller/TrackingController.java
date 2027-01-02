package com.logiflow.tracking.controller;

import com.logiflow.tracking.application.TrackingQueries;
import com.logiflow.tracking.application.live.LiveQueries;
import com.logiflow.tracking.dto.view.DeliveryView;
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
    private final LiveQueries live;

    public TrackingController(TrackingQueries queries, LiveQueries live) {
        this.queries = queries;
        this.live = live;
    }

    @GetMapping("/drivers/{driverId}/tour")
    public TourView tour(@PathVariable UUID driverId) {
        return queries.tour(driverId);
    }

    @GetMapping("/deliveries/{deliveryId}")
    public DeliveryView delivery(@PathVariable UUID deliveryId, JwtAuthenticationToken authentication) {
        return live.delivery(deliveryId, authentication.getToken().getSubject(), isAdmin(authentication));
    }

    public static boolean isAdmin(JwtAuthenticationToken authentication) {
        return authentication.getAuthorities().contains(ADMIN);
    }
}
