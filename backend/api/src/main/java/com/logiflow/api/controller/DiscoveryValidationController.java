package com.logiflow.api.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/discovery")
public class DiscoveryValidationController {

    @GetMapping("/test")
    public Map<String, String> testDiscovery() {
        return Map.of(
                "service", "logiflow-api",
                "status", "OK"
        );
    }
}