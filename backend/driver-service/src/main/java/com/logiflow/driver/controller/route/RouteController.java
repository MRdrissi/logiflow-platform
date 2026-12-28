package com.logiflow.driver.controller.route;

import com.logiflow.driver.application.query.RouteQueries;
import com.logiflow.driver.dto.route.RouteView;

import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

// The token alone identifies the driver.
@RestController
@RequestMapping("/api/drivers/me")
public class RouteController {

    private final RouteQueries routes;

    public RouteController(RouteQueries routes) {
        this.routes = routes;
    }

    @GetMapping("/route")
    public RouteView current(JwtAuthenticationToken authentication) {
        return RouteView.from(routes.current(authentication.getToken().getSubject()));
    }

    @GetMapping("/routes/{reference}")
    public RouteView detail(
            @PathVariable String reference, JwtAuthenticationToken authentication
    ) {
        return RouteView.from(routes.detail(authentication.getToken().getSubject(), reference));
    }
}
