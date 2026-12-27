package com.logiflow.driver.controller;

import com.logiflow.driver.application.command.shift.ShiftHandler;
import com.logiflow.driver.dto.DriverView;

import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

// The token alone identifies the driver.
@RestController
@RequestMapping("/api/drivers/me/shift")
public class ShiftController {

    private final ShiftHandler shifts;

    public ShiftController(ShiftHandler shifts) {
        this.shifts = shifts;
    }

    @PostMapping("/start")
    public DriverView start(JwtAuthenticationToken authentication) {
        return DriverView.from(shifts.start(authentication.getToken().getSubject()));
    }

    @PostMapping("/end")
    public DriverView end(JwtAuthenticationToken authentication) {
        return DriverView.from(shifts.end(authentication.getToken().getSubject()));
    }
}
