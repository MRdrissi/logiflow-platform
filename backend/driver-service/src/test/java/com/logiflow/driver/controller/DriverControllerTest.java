package com.logiflow.driver.controller;

import com.logiflow.driver.application.command.CreateDriverHandler;
import com.logiflow.driver.application.command.SendInvitationHandler;
import com.logiflow.driver.controller.error.ApiExceptionHandler;
import com.logiflow.driver.domain.exception.account.AccountAlreadyActivatedException;
import com.logiflow.driver.domain.exception.account.EmailAlreadyUsedException;
import com.logiflow.driver.domain.exception.account.IdentityServiceUnavailableException;
import com.logiflow.driver.domain.exception.driver.DriverNotFoundException;
import com.logiflow.driver.domain.exception.driver.RegistrationNumberAlreadyUsedException;
import com.logiflow.driver.domain.model.enums.AccountStatus;
import com.logiflow.driver.domain.repository.DepotStore;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Clock;
import java.time.ZoneOffset;
import java.util.List;
import java.util.stream.Stream;

import static com.logiflow.driver.DriverFixtures.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class DriverControllerTest {

    private final DepotStore depots = mock(DepotStore.class);
    private final CreateDriverHandler create = mock(CreateDriverHandler.class);
    private final SendInvitationHandler invite = mock(SendInvitationHandler.class);

    private final MockMvc mvc = MockMvcBuilders
            .standaloneSetup(new DriverController(depots, create, invite))
            .setControllerAdvice(new ApiExceptionHandler(Clock.fixed(NOW, ZoneOffset.UTC)))
            .build();

    private ResultActions postDriver(String body) throws Exception {
        return mvc.perform(post("/api/drivers")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    @Test
    void listsDepots() throws Exception {
        when(depots.findAll()).thenReturn(List.of(RABAT));

        mvc.perform(get("/api/drivers/depots"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].length()").value(5))
                .andExpect(jsonPath("$[0].code").value("RABAT"))
                .andExpect(jsonPath("$[0].latitude").value(34.0209));
    }

    @Test
    void createsADriver() throws Exception {
        when(create.handle(COMMAND)).thenReturn(driver(AccountStatus.SENT));

        postDriver(REQUEST)
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/drivers/" + DRIVER_ID))
                .andExpect(jsonPath("$.length()").value(14))
                .andExpect(jsonPath("$.accountStatus").value("SENT"))
                .andExpect(jsonPath("$.availability").value("OFFLINE"))
                .andExpect(jsonPath("$.vehicle.maxWeightKg").value(500))
                .andExpect(jsonPath("$.vehicle.maxVolumeM3").value(3))
                .andExpect(jsonPath("$.load.parcelCount").value(0))
                .andExpect(jsonPath("$.version").value(1));
    }

    // Each row replaces one part of a valid body.
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "\"CAR\" | \"TRUCK\"",
            "\"brand\": \"Renault\" | \"brand\": null",
            "\"brand\": \"Renault\" | \"brand\": \"Renault\", \"maxWeightKg\": 900",
            "\"depotCode\" | \"accountStatus\": \"ACTIVE\", \"depotCode\"",
            "\"depotCode\" | \"password\": \"secret\", \"depotCode\"",
            "youssef.test@example.com | youssef"
    })
    void refusesInvalidInput(String valid, String invalid) throws Exception {
        postDriver(REQUEST.replace(valid, invalid))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        verifyNoInteractions(create);
    }

    static Stream<Arguments> failures() {
        return Stream.of(
                Arguments.of(new EmailAlreadyUsedException(), 409, "EMAIL_ALREADY_USED"),
                Arguments.of(new RegistrationNumberAlreadyUsedException(),
                        409, "REGISTRATION_NUMBER_ALREADY_USED"),
                Arguments.of(new AccountAlreadyActivatedException(),
                        409, "ACCOUNT_ALREADY_ACTIVATED"),
                Arguments.of(new DriverNotFoundException(), 404, "DRIVER_NOT_FOUND"),
                Arguments.of(new IdentityServiceUnavailableException("HTTP 500"),
                        503, "IDENTITY_SERVICE_UNAVAILABLE"),
                Arguments.of(new IllegalStateException("internal detail"),
                        500, "INTERNAL_ERROR")
        );
    }

    @ParameterizedTest
    @MethodSource("failures")
    void mapsFailuresToContractErrors(
            RuntimeException failure, int status, String code
    ) throws Exception {
        when(invite.handle(any())).thenThrow(failure);

        mvc.perform(post("/api/drivers/" + DRIVER_ID + "/invitation"))
                .andExpect(status().is(status))
                .andExpect(jsonPath("$.code").value(code))
                .andExpect(jsonPath("$.length()").value(5));
    }
}
