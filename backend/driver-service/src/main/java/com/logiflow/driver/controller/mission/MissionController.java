package com.logiflow.driver.controller.mission;

import com.logiflow.driver.application.query.MissionQueries;
import com.logiflow.driver.domain.model.mission.Mission;

import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

// The token alone identifies the driver.
@RestController
@RequestMapping("/api/drivers/me/missions")
public class MissionController {

    private final MissionQueries missions;

    public MissionController(MissionQueries missions) {
        this.missions = missions;
    }

    @GetMapping
    public List<Mission> list(JwtAuthenticationToken authentication) {
        return missions.list(authentication.getToken().getSubject());
    }

    @GetMapping("/{deliveryId}")
    public Mission detail(
            @PathVariable UUID deliveryId, JwtAuthenticationToken authentication
    ) {
        return missions.detail(authentication.getToken().getSubject(), deliveryId);
    }
}
