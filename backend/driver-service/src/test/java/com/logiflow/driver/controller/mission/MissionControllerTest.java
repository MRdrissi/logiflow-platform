package com.logiflow.driver.controller.mission;

import com.logiflow.driver.application.command.mission.AcknowledgeMissionHandler;
import com.logiflow.driver.application.command.mission.StartDropOffHandler;
import com.logiflow.driver.application.command.mission.StartPickupHandler;
import com.logiflow.driver.application.command.mission.StartReturnHandler;
import com.logiflow.driver.application.query.MissionQueries;
import com.logiflow.driver.controller.error.ApiExceptionHandler;
import com.logiflow.driver.domain.exception.mission.MissionNotAcknowledgedException;
import com.logiflow.driver.domain.exception.mission.MissionNotFoundException;
import com.logiflow.driver.domain.exception.mission.MissionRemovedException;
import com.logiflow.driver.domain.exception.route.RouteNotStartedException;
import com.logiflow.driver.domain.exception.route.StopNotNextException;
import com.logiflow.driver.domain.exception.shift.DriverOfflineException;
import com.logiflow.driver.domain.model.mission.MissionStatus;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Clock;
import java.time.ZoneOffset;
import java.util.List;

import static com.logiflow.driver.DriverFixtures.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class MissionControllerTest {

    private final MissionQueries missions = mock(MissionQueries.class);

    private final AcknowledgeMissionHandler acknowledge =
            mock(AcknowledgeMissionHandler.class);

    private final StartPickupHandler startPickup = mock(StartPickupHandler.class);
    private final StartDropOffHandler startDropOff = mock(StartDropOffHandler.class);
    private final StartReturnHandler startReturn = mock(StartReturnHandler.class);

    private final MockMvc mvc = MockMvcBuilders
            .standaloneSetup(new MissionController(
                    missions, acknowledge, startPickup, startDropOff, startReturn))
            .setControllerAdvice(new ApiExceptionHandler(Clock.fixed(NOW, ZoneOffset.UTC)))
            .build();

    private ResultActions call(String path) throws Exception {
        return perform(get("/api/drivers/me/missions" + path));
    }

    private ResultActions acknowledge() throws Exception {
        return perform(post("/api/drivers/me/missions/{id}/acknowledge",
                MISSION.deliveryId()));
    }

    private ResultActions startPickup() throws Exception {
        return perform(post("/api/drivers/me/missions/{id}/start-pickup",
                MISSION.deliveryId()));
    }

    private ResultActions perform(MockHttpServletRequestBuilder request) throws Exception {

        Jwt token = Jwt.withTokenValue("token")
                .header("alg", "none").subject("account-1").build();

        return mvc.perform(request.principal(new JwtAuthenticationToken(token)));
    }

    @Test
    void returnsTheContractBody() throws Exception {
        when(missions.list("account-1")).thenReturn(List.of(MISSION));

        call("").andExpect(status().isOk())
                .andExpect(content().json("[" + MISSION_BODY + "]",
                        JsonCompareMode.STRICT));
    }

    @Test
    void returnsOneMission() throws Exception {
        when(missions.detail("account-1", MISSION.deliveryId())).thenReturn(MISSION);

        call("/" + MISSION.deliveryId()).andExpect(status().isOk())
                .andExpect(jsonPath("$.reference").value("LF-20270110-0042"));
    }

    @Test
    void acknowledgesTheMissionOfTheTokenOwner() throws Exception {
        when(acknowledge.handle("account-1", MISSION.deliveryId()))
                .thenReturn(mission(MissionStatus.ACKNOWLEDGED, NOW, null));

        acknowledge().andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACKNOWLEDGED"))
                .andExpect(jsonPath("$.acknowledgedAt").value("2027-01-10T12:00:00Z"));
    }

    @Test
    void refusesToAcknowledgeARemovedMission() throws Exception {
        when(acknowledge.handle("account-1", MISSION.deliveryId()))
                .thenThrow(new MissionRemovedException());

        acknowledge().andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("MISSION_REMOVED"));
    }

    @Test
    void asksForTheDepartureOfTheTokenOwner() throws Exception {
        when(startPickup.handle("account-1", MISSION.deliveryId()))
                .thenReturn(departing(NOW));

        startPickup().andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACKNOWLEDGED"))
                .andExpect(jsonPath("$.pickupRequestedAt").value("2027-01-10T12:00:00Z"))
                .andExpect(jsonPath("$.pickupStartedAt").isEmpty());
    }

    @Test
    void asksForTheDepartureToTheRecipient() throws Exception {
        when(startDropOff.handle("account-1", MISSION.deliveryId()))
                .thenReturn(leavingForTheDropOff(NOW))
                .thenThrow(new StopNotNextException());
        String path = "/api/drivers/me/missions/{id}/start-drop-off";

        perform(post(path, MISSION.deliveryId())).andExpect(status().isOk())
                .andExpect(jsonPath("$.dropOffRequestedAt").value("2027-01-10T12:00:00Z"))
                .andExpect(jsonPath("$.dropOffStartedAt").isEmpty());
        perform(post(path, MISSION.deliveryId())).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STOP_NOT_NEXT"));
    }

    @Test
    void asksForTheDepartureToTheSender() throws Exception {
        when(startReturn.handle("account-1", MISSION.deliveryId())).thenThrow(new StopNotNextException());
        perform(post("/api/drivers/me/missions/{id}/start-return", MISSION.deliveryId()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STOP_NOT_NEXT"));
    }

    @Test
    void explainsWhyTheDepartureIsRefused() throws Exception {
        when(startPickup.handle("account-1", MISSION.deliveryId()))
                .thenThrow(new MissionRemovedException())
                .thenThrow(new MissionNotAcknowledgedException())
                .thenThrow(new StopNotNextException())
                .thenThrow(new RouteNotStartedException())
                .thenThrow(new DriverOfflineException());

        for (String code : List.of("MISSION_REMOVED", "MISSION_NOT_ACKNOWLEDGED",
                "STOP_NOT_NEXT", "ROUTE_NOT_STARTED", "DRIVER_OFFLINE")) {
            startPickup().andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value(code));
        }
    }

    @Test
    void explainsRefusals() throws Exception {
        when(missions.detail("account-1", MISSION.deliveryId()))
                .thenThrow(new MissionNotFoundException());

        call("/" + MISSION.deliveryId()).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("MISSION_NOT_FOUND"));
        call("/42").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }
}
