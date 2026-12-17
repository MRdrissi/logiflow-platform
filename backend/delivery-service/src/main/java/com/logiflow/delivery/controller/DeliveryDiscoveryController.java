package com.logiflow.delivery.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/deliveries/discovery")
public class DeliveryDiscoveryController {

    @GetMapping("/test")
    public Map<String, String> testDiscovery() {
        return Map.of(
                "service", "delivery-service",
                "status", "OK"
        );
    }
}
