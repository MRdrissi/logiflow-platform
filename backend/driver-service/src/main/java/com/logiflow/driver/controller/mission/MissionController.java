package com.logiflow.driver.controller.mission;

import com.logiflow.driver.application.command.mission.AcknowledgeMissionHandler;
import com.logiflow.driver.application.command.mission.StartDropOffHandler;
import com.logiflow.driver.application.command.mission.StartPickupHandler;
import com.logiflow.driver.application.command.mission.StartReturnHandler;
import com.logiflow.driver.application.query.MissionQueries;
import com.logiflow.driver.domain.model.mission.Mission;

import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

// The token alone identifies the driver.
@RestController
@RequestMapping("/api/drivers/me/missions")
public class MissionController {

    private final MissionQueries missions;
    private final AcknowledgeMissionHandler acknowledge;
    private final StartPickupHandler startPickup;
    private final StartDropOffHandler startDropOff;
    private final StartReturnHandler startReturn;

    public MissionController(
            MissionQueries missions, AcknowledgeMissionHandler acknowledge,
            StartPickupHandler startPickup, StartDropOffHandler startDropOff,
            StartReturnHandler startReturn
    ) {
        this.missions = missions;
        this.acknowledge = acknowledge;
        this.startPickup = startPickup;
        this.startDropOff = startDropOff;
        this.startReturn = startReturn;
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

    @PostMapping("/{deliveryId}/acknowledge")
    public Mission acknowledge(
            @PathVariable UUID deliveryId, JwtAuthenticationToken authentication
    ) {
        return acknowledge.handle(authentication.getToken().getSubject(), deliveryId);
    }

    @PostMapping("/{deliveryId}/start-pickup")
    public Mission startPickup(
            @PathVariable UUID deliveryId, JwtAuthenticationToken authentication
    ) {
        return startPickup.handle(authentication.getToken().getSubject(), deliveryId);
    }

    @PostMapping("/{deliveryId}/start-drop-off")
    public Mission startDropOff(
            @PathVariable UUID deliveryId, JwtAuthenticationToken authentication
    ) {
        return startDropOff.handle(authentication.getToken().getSubject(), deliveryId);
    }

    @PostMapping("/{deliveryId}/start-return")
    public Mission startReturn(
            @PathVariable UUID deliveryId, JwtAuthenticationToken authentication
    ) {
        return startReturn.handle(authentication.getToken().getSubject(), deliveryId);
    }
}
