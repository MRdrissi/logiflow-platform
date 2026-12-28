package com.logiflow.driver.controller.mission;

import com.logiflow.driver.application.query.MissionQueries;
import com.logiflow.driver.controller.error.ApiExceptionHandler;
import com.logiflow.driver.domain.exception.mission.MissionNotFoundException;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Clock;
import java.time.ZoneOffset;
import java.util.List;

import static com.logiflow.driver.DriverFixtures.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class MissionControllerTest {

    private final MissionQueries missions = mock(MissionQueries.class);

    private final MockMvc mvc = MockMvcBuilders
            .standaloneSetup(new MissionController(missions))
            .setControllerAdvice(new ApiExceptionHandler(Clock.fixed(NOW, ZoneOffset.UTC)))
            .build();

    private ResultActions call(String path) throws Exception {

        Jwt token = Jwt.withTokenValue("token")
                .header("alg", "none").subject("account-1").build();

        return mvc.perform(get("/api/drivers/me/missions" + path)
                .principal(new JwtAuthenticationToken(token)));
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
    void explainsRefusals() throws Exception {
        when(missions.detail("account-1", MISSION.deliveryId()))
                .thenThrow(new MissionNotFoundException());

        call("/" + MISSION.deliveryId()).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("MISSION_NOT_FOUND"));
        call("/42").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }
}
