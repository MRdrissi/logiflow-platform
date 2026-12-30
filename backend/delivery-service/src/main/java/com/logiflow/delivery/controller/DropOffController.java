package com.logiflow.delivery.controller;

import com.logiflow.delivery.application.command.DropOffHandler;
import com.logiflow.delivery.dto.CodeRequest;
import com.logiflow.delivery.dto.DropOffView;

import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

// Drop-off by the driver who has the parcel, contract section 6.8.
@RestController
@RequestMapping("/api/deliveries/{id}/drop-off")
public class DropOffController {

    private final DropOffHandler dropOff;

    public DropOffController(DropOffHandler dropOff) {
        this.dropOff = dropOff;
    }

    @GetMapping
    public DropOffView find(@PathVariable UUID id, JwtAuthenticationToken authentication) {
        return dropOff.find(authentication.getToken().getSubject(), id);
    }

    @PostMapping("/arrival")
    public DropOffView arrive(@PathVariable UUID id, JwtAuthenticationToken authentication) {
        return dropOff.arrive(authentication.getToken().getSubject(), id);
    }

    @PostMapping("/code")
    public DropOffView resendCode(@PathVariable UUID id, JwtAuthenticationToken authentication) {
        return dropOff.resendCode(authentication.getToken().getSubject(), id);
    }

    @PostMapping(path = "/verification", consumes = "application/json")
    public DropOffView verify(@PathVariable UUID id, @RequestBody CodeRequest body,
                              JwtAuthenticationToken authentication) {
        return dropOff.verify(authentication.getToken().getSubject(), id, body.code());
    }

    @PostMapping("/confirmation")
    public DropOffView confirm(@PathVariable UUID id, JwtAuthenticationToken authentication) {
        return dropOff.confirm(authentication.getToken().getSubject(), id);
    }
}
