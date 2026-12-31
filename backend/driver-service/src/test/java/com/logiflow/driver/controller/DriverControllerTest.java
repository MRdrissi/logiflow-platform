package com.logiflow.driver.controller;

import com.logiflow.driver.application.command.CreateDriverHandler;
import com.logiflow.driver.application.command.OpenProfileHandler;
import com.logiflow.driver.application.command.UpdateDriverHandler;
import com.logiflow.driver.application.command.invitation.SendInvitationHandler;
import com.logiflow.driver.application.query.DriverQueries;
import com.logiflow.driver.controller.error.ApiExceptionHandler;
import com.logiflow.driver.domain.exception.account.AccountAlreadyActivatedException;
import com.logiflow.driver.domain.exception.account.EmailAlreadyUsedException;
import com.logiflow.driver.domain.exception.account.IdentityServiceUnavailableException;
import com.logiflow.driver.domain.exception.driver.DriverNotFoundException;
import com.logiflow.driver.domain.exception.driver.RegistrationNumberAlreadyUsedException;
import com.logiflow.driver.domain.exception.update.DriverBusyException;
import com.logiflow.driver.domain.exception.update.DriverVersionConflictException;
import com.logiflow.driver.domain.model.activity.CurrentWork;
import com.logiflow.driver.domain.model.activity.CurrentWork.Activity;
import com.logiflow.driver.domain.model.activity.CurrentWork.ActivityStatus;
import com.logiflow.driver.domain.model.activity.CurrentWork.Load;
import com.logiflow.driver.domain.model.enums.AccountStatus;
import com.logiflow.driver.domain.model.enums.Availability;
import com.logiflow.driver.domain.model.enums.VehicleType;
import com.logiflow.driver.domain.repository.DepotStore;
import com.logiflow.driver.domain.repository.DriverFilter;
import com.logiflow.driver.dto.DriverPage;
import com.logiflow.driver.dto.DriverView;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.stream.Stream;

import static com.logiflow.driver.DriverFixtures.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class DriverControllerTest {

    private final DepotStore depots = mock(DepotStore.class);
    private final CreateDriverHandler create = mock(CreateDriverHandler.class);
    private final UpdateDriverHandler update = mock(UpdateDriverHandler.class);
    private final SendInvitationHandler invite = mock(SendInvitationHandler.class);
    private final OpenProfileHandler openProfile = mock(OpenProfileHandler.class);
    private final DriverQueries queries = mock(DriverQueries.class);

    private final MockMvc mvc = MockMvcBuilders
            .standaloneSetup(new DriverController(
                    depots, create, update, invite, openProfile, queries))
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
                .andExpect(jsonPath("$.length()").value(15))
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

    private ResultActions putDriver(String body) throws Exception {
        return mvc.perform(put("/api/drivers/" + DRIVER_ID)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    @Test
    void updatesADriver() throws Exception {
        when(update.handle(update(IDENTITY))).thenReturn(driver(AccountStatus.ACTIVE));

        putDriver(REQUEST.replaceFirst("\\{", "{\"expectedVersion\": 1,"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(DRIVER_ID.toString()))
                .andExpect(jsonPath("$.accountStatus").value("ACTIVE"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            "\"expectedVersion\": 0,",
            "\"expectedVersion\": 1, \"availability\": \"AVAILABLE\",",
            "\"expectedVersion\": 1, \"load\": {},"
    })
    void refusesInvalidUpdate(String fields) throws Exception {
        putDriver(REQUEST.replaceFirst("\\{", "{" + fields))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        verifyNoInteractions(update);
    }

    @Test
    void listsDrivers() throws Exception {
        var filter = new DriverFilter(1, 5, "41235",
                AccountStatus.SENT, Availability.OFFLINE, VehicleType.CAR);
        when(queries.list(filter)).thenReturn(
                DriverPage.of(List.of(DriverView.from(driver(AccountStatus.SENT))), filter, 6));

        mvc.perform(get("/api/drivers?page=1&size=5&search= 41235 &accountStatus=SENT"
                        + "&availability=OFFLINE&vehicleType=CAR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(5))
                .andExpect(jsonPath("$.content[0].id").value(DRIVER_ID.toString()))
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.totalElements").value(6))
                .andExpect(jsonPath("$.totalPages").value(2));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "?page=-1", "?size=0", "?size=101", "?page=first",
            "?accountStatus=ACCEPTED", "?availability=ONLINE", "?vehicleType=TRUCK",
            "/not-a-uuid"
    })
    void refusesInvalidQuery(String query) throws Exception {
        mvc.perform(get("/api/drivers" + query))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        verifyNoInteractions(queries);
    }

    @Test
    void showsADriver() throws Exception {
        when(queries.detail(DRIVER_ID)).thenReturn(DriverView.from(
                driver(AccountStatus.ACTIVE),
                new CurrentWork(
                        new Activity(ActivityStatus.IN_PROGRESS, "RT-038", 2, 4,
                                Instant.parse("2027-01-11T10:58:00Z")),
                        new Load(2, new BigDecimal("6.5"), new BigDecimal("0.02")))));

        mvc.perform(get("/api/drivers/" + DRIVER_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(15))
                .andExpect(jsonPath("$.activity.length()").value(5))
                .andExpect(jsonPath("$.activity.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.activity.routeReference").value("RT-038"))
                .andExpect(jsonPath("$.activity.completedStops").value(2))
                .andExpect(jsonPath("$.activity.totalStops").value(4))
                .andExpect(jsonPath("$.activity.nextArrivalAt").value("2027-01-11T10:58:00Z"))
                .andExpect(jsonPath("$.load.parcelCount").value(2))
                .andExpect(jsonPath("$.load.weightKg").value(6.5));
    }

    @Test
    void findsTheOwnProfileFromTheTokenOnly() throws Exception {
        when(openProfile.handle("account-1")).thenReturn(driver(AccountStatus.ACTIVE));

        Jwt token = Jwt.withTokenValue("token")
                .header("alg", "none").subject("account-1").build();

        mvc.perform(get("/api/drivers/me").principal(new JwtAuthenticationToken(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accountStatus").value("ACTIVE"));

        verifyNoInteractions(queries);
    }

    static Stream<Arguments> failures() {
        return Stream.of(
                Arguments.of(new EmailAlreadyUsedException(), 409, "EMAIL_ALREADY_USED"),
                Arguments.of(new RegistrationNumberAlreadyUsedException(),
                        409, "REGISTRATION_NUMBER_ALREADY_USED"),
                Arguments.of(new AccountAlreadyActivatedException(),
                        409, "ACCOUNT_ALREADY_ACTIVATED"),
                Arguments.of(new DriverVersionConflictException(), 409, "VERSION_CONFLICT"),
                Arguments.of(new DriverBusyException(), 409, "DRIVER_BUSY"),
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
