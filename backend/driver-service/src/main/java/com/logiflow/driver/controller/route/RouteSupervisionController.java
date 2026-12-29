package com.logiflow.driver.controller.route;

import com.logiflow.driver.application.query.RouteQueries;
import com.logiflow.driver.dto.route.RouteView;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

// SecurityConfig reserves this path for ADMIN.
@RestController
@RequestMapping("/api/drivers/routes")
public class RouteSupervisionController {

    private final RouteQueries routes;

    public RouteSupervisionController(RouteQueries routes) {
        this.routes = routes;
    }

    @GetMapping("/{routeId}")
    public RouteView detail(@PathVariable UUID routeId) {
        return RouteView.from(routes.detail(routeId));
    }
}
