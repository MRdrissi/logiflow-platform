package com.logiflow.delivery.controller;

import com.logiflow.delivery.application.command.ReturnHandler;
import com.logiflow.delivery.dto.CodeRequest;
import com.logiflow.delivery.dto.ReturnView;

import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

// Return to the sender by the driver who has the parcel, contract section 6.9.
@RestController
@RequestMapping("/api/deliveries/{id}/return")
public class ReturnController {

    private final ReturnHandler returns;

    public ReturnController(ReturnHandler returns) {
        this.returns = returns;
    }

    @GetMapping
    public ReturnView find(@PathVariable UUID id, JwtAuthenticationToken authentication) {
        return returns.find(authentication.getToken().getSubject(), id);
    }

    @PostMapping("/arrival")
    public ReturnView arrive(@PathVariable UUID id, JwtAuthenticationToken authentication) {
        return returns.arrive(authentication.getToken().getSubject(), id);
    }

    @PostMapping("/code")
    public ReturnView resendCode(@PathVariable UUID id, JwtAuthenticationToken authentication) {
        return returns.resendCode(authentication.getToken().getSubject(), id);
    }

    @PostMapping(path = "/confirmation", consumes = "application/json")
    public ReturnView confirm(@PathVariable UUID id, @RequestBody CodeRequest body,
                              JwtAuthenticationToken authentication) {
        return returns.confirm(authentication.getToken().getSubject(), id, body.code());
    }
}
