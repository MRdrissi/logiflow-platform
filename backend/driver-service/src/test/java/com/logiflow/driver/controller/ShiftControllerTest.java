package com.logiflow.driver.controller;

import com.logiflow.driver.application.command.shift.ShiftHandler;
import com.logiflow.driver.controller.error.ApiExceptionHandler;
import com.logiflow.driver.domain.exception.shift.AccountSuspendedException;
import com.logiflow.driver.domain.exception.update.DriverBusyException;
import com.logiflow.driver.domain.model.enums.AccountStatus;
import com.logiflow.driver.domain.model.enums.Availability;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Clock;
import java.time.ZoneOffset;

import static com.logiflow.driver.DriverFixtures.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ShiftControllerTest {

    private final ShiftHandler shifts = mock(ShiftHandler.class);

    private final MockMvc mvc = MockMvcBuilders
            .standaloneSetup(new ShiftController(shifts))
            .setControllerAdvice(new ApiExceptionHandler(Clock.fixed(NOW, ZoneOffset.UTC)))
            .build();

    private ResultActions call(String operation) throws Exception {

        Jwt token = Jwt.withTokenValue("token")
                .header("alg", "none").subject("account-1").build();

        return mvc.perform(post("/api/drivers/me/shift/" + operation)
                .principal(new JwtAuthenticationToken(token)));
    }

    @Test
    void startsTheShiftOfTheTokenOwner() throws Exception {
        when(shifts.start("account-1")).thenReturn(
                onShift(AccountStatus.ACTIVE, Availability.AVAILABLE));

        call("start")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.availability").value("AVAILABLE"))
                .andExpect(jsonPath("$.shiftStartedAt").value("2027-01-10T12:00:00Z"));
    }

    @Test
    void endsTheShiftOfTheTokenOwner() throws Exception {
        when(shifts.end("account-1")).thenReturn(driver(AccountStatus.ACTIVE));

        call("end")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.availability").value("OFFLINE"))
                .andExpect(jsonPath("$.shiftStartedAt").isEmpty());
    }

    @Test
    void explainsRefusals() throws Exception {
        when(shifts.start("account-1")).thenThrow(new AccountSuspendedException());
        when(shifts.end("account-1")).thenThrow(new DriverBusyException());

        call("start")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ACCOUNT_SUSPENDED"));
        call("end")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DRIVER_BUSY"));
    }
}
