package com.logiflow.delivery.controller;

import com.logiflow.delivery.application.command.PickupHandler;
import com.logiflow.delivery.dto.PickupView;

import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

// Pickup by the assigned driver, contract section 6.7.
@RestController
@RequestMapping("/api/deliveries/{id}/pickup")
public class PickupController {

    private final PickupHandler pickup;

    public PickupController(PickupHandler pickup) {
        this.pickup = pickup;
    }

    private record Confirmation(String code) {

        // The value must never reach a log.
        @Override
        public String toString() {
            return "Confirmation";
        }
    }

    @GetMapping
    public PickupView find(@PathVariable UUID id, JwtAuthenticationToken authentication) {
        return pickup.find(authentication.getToken().getSubject(), id);
    }

    @PostMapping("/arrival")
    public PickupView arrive(@PathVariable UUID id, JwtAuthenticationToken authentication) {
        return pickup.arrive(authentication.getToken().getSubject(), id);
    }

    @PostMapping("/code")
    public PickupView resendCode(@PathVariable UUID id, JwtAuthenticationToken authentication) {
        return pickup.resendCode(authentication.getToken().getSubject(), id);
    }

    @PostMapping(path = "/confirmation", consumes = "application/json")
    public PickupView confirm(@PathVariable UUID id, @RequestBody Confirmation body,
                              JwtAuthenticationToken authentication) {
        return pickup.confirm(authentication.getToken().getSubject(), id, body.code());
    }
}
