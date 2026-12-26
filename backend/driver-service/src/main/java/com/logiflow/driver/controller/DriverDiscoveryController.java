package com.logiflow.driver.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/drivers/discovery")
public class DriverDiscoveryController {

    @GetMapping("/test")
    public Map<String, String> testDiscovery() {
        return Map.of(
                "service", "driver-service",
                "status", "OK"
        );
    }
}
