package com.logiflow.driver.controller.incident;

import com.logiflow.driver.application.command.incident.ReportIncidentHandler;
import com.logiflow.driver.application.query.IncidentQueries;
import com.logiflow.driver.controller.error.ApiExceptionHandler;
import com.logiflow.driver.domain.command.ReportIncident;
import com.logiflow.driver.domain.exception.incident.IdempotencyConflictException;
import com.logiflow.driver.domain.exception.incident.IncidentNotFoundException;
import com.logiflow.driver.domain.exception.mission.MissionCompletedException;
import com.logiflow.driver.domain.model.incident.Incident;
import com.logiflow.driver.domain.model.incident.IncidentReason;
import com.logiflow.driver.domain.model.incident.IncidentScope;
import com.logiflow.driver.domain.model.incident.IncidentStepType;
import com.logiflow.driver.domain.repository.incident.IncidentFilter;
import com.logiflow.driver.dto.incident.IncidentPage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static com.logiflow.driver.DriverFixtures.NOW;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class IncidentControllerTest {

    private static final UUID KEY = UUID.fromString("4c1d7e2a-9b35-4f60-8a17-2e6d5c0b9f38");
    private static final UUID DRIVER = UUID.fromString("5d0c4f0e-3f0b-4a53-9d0e-0b8f5a4c7e21");
    private static final UUID DELIVERY = UUID.fromString("a18a512b-7f91-44ac-8f07-c5e29e2db311");
    private static final Instant REPORTED_AT = Instant.parse("2027-01-11T09:56:00Z");
    private static final Incident.Position HAY_RIAD =
            new Incident.Position(new BigDecimal("33.957"), new BigDecimal("-6.87"));

    // The examples of the contract, section 6.17.
    private static final String REQUEST = """
            {
              "scope": "ROUTE",
              "reason": "VEHICLE_BREAKDOWN",
              "description": "The van will not start.",
              "deliveryId": null,
              "position": { "latitude": 33.957, "longitude": -6.87 }
            }
            """;

    private static final String BODY = """
            {
              "id": "4c1d7e2a-9b35-4f60-8a17-2e6d5c0b9f38",
              "reference": "INC-014",
              "scope": "ROUTE",
              "reason": "VEHICLE_BREAKDOWN",
              "description": "The van will not start.",
              "reportedBy": {
                "driverId": "5d0c4f0e-3f0b-4a53-9d0e-0b8f5a4c7e21",
                "firstName": "Omar",
                "lastName": "Idrissi"
              },
              "route": { "id": "9f4e2b7c-6d1a-4c38-8b05-7e3f2a1d0c94", "reference": "RT-032" },
              "position": { "latitude": 33.957, "longitude": -6.87 },
              "reportedAt": "2027-01-11T09:56:00Z",
              "operations": [
                {
                  "deliveryId": "a18a512b-7f91-44ac-8f07-c5e29e2db311",
                  "deliveryReference": "LF-20270110-000001",
                  "parcelOnBoard": true
                }
              ],
              "timeline": [
                {
                  "type": "REPORTED",
                  "occurredAt": "2027-01-11T09:56:00Z",
                  "deliveryId": null,
                  "driver": null,
                  "attempt": null,
                  "nextAttemptAt": null
                },
                {
                  "type": "TRANSFER_ASSIGNED",
                  "occurredAt": "2027-01-11T09:57:00Z",
                  "deliveryId": "a18a512b-7f91-44ac-8f07-c5e29e2db311",
                  "driver": {
                    "driverId": "7c9e6679-7425-40de-944b-e07fc1f90ae7",
                    "firstName": "Sara",
                    "lastName": "Amrani"
                  },
                  "attempt": null,
                  "nextAttemptAt": null
                },
                {
                  "type": "ATTEMPT_RESCHEDULED",
                  "occurredAt": "2027-01-11T09:58:00Z",
                  "deliveryId": "a18a512b-7f91-44ac-8f07-c5e29e2db311",
                  "driver": null,
                  "attempt": 1,
                  "nextAttemptAt": "2027-01-11T10:28:00Z"
                }
              ]
            }
            """;

    private static final Incident INCIDENT = new Incident(KEY, "INC-014", IncidentScope.ROUTE,
            IncidentReason.VEHICLE_BREAKDOWN, "The van will not start.",
            new Incident.Reporter(DRIVER, "Omar", "Idrissi"),
            new Incident.Route(UUID.fromString("9f4e2b7c-6d1a-4c38-8b05-7e3f2a1d0c94"), "RT-032"),
            HAY_RIAD, REPORTED_AT,
            List.of(new Incident.Operation(DELIVERY, "LF-20270110-000001", true)),
            List.of(new Incident.Step(IncidentStepType.REPORTED, REPORTED_AT, null, null, null, null),
                    new Incident.Step(IncidentStepType.TRANSFER_ASSIGNED, REPORTED_AT.plusSeconds(60), DELIVERY,
                            new Incident.StepDriver(UUID.fromString("7c9e6679-7425-40de-944b-e07fc1f90ae7"),
                                    "Sara", "Amrani"), null, null),
                    new Incident.Step(IncidentStepType.ATTEMPT_RESCHEDULED, REPORTED_AT.plusSeconds(120), DELIVERY,
                            null, 1, REPORTED_AT.plusSeconds(1920))));

    private static final ReportIncident COMMAND = new ReportIncident(KEY, IncidentScope.ROUTE,
            IncidentReason.VEHICLE_BREAKDOWN, "The van will not start.", null, HAY_RIAD);

    private final ReportIncidentHandler report = mock(ReportIncidentHandler.class);
    private final IncidentQueries incidents = mock(IncidentQueries.class);

    private final MockMvc mvc = MockMvcBuilders
            .standaloneSetup(new DriverIncidentController(report, incidents),
                    new IncidentSupervisionController(incidents))
            .setControllerAdvice(new ApiExceptionHandler(Clock.fixed(NOW, ZoneOffset.UTC)))
            .build();

    private static JwtAuthenticationToken driver() {
        return new JwtAuthenticationToken(Jwt.withTokenValue("token")
                .header("alg", "none").subject("account-1").build());
    }

    private ResultActions report(String body) throws Exception {
        return mvc.perform(post("/api/drivers/me/incidents").principal(driver())
                .header("Idempotency-Key", KEY.toString())
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    void createsAnIncidentWithTheContractBody() throws Exception {
        when(report.handle("account-1", COMMAND)).thenReturn(INCIDENT);

        report(REQUEST).andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/drivers/me/incidents/" + KEY))
                .andExpect(content().json(BODY, JsonCompareMode.STRICT));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "", "null", "{}", "{\"scope\":\"ROUTE\",\"reason\":\"OTHER\"}",
            "{\"scope\":\"ROUTE\",\"reason\":\"LATE\"}",
            "{\"scope\":\"ROUTE\",\"reason\":\"VEHICLE_BREAKDOWN\",\"status\":\"FAILED\"}",
            "{\"scope\":\"ROUTE\",\"reason\":\"VEHICLE_BREAKDOWN\",\"position\":{\"latitude\":33.9}}"
    })
    void refusesAnInvalidReport(String body) throws Exception {
        report(body).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        verifyNoInteractions(report);
    }

    @Test
    void requiresTheKeyOfTheReport() throws Exception {
        mvc.perform(post("/api/drivers/me/incidents").principal(driver())
                        .contentType(MediaType.APPLICATION_JSON).content(REQUEST))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        mvc.perform(post("/api/drivers/me/incidents").principal(driver())
                        .header("Idempotency-Key", "1-1-1-1-1")
                        .contentType(MediaType.APPLICATION_JSON).content(REQUEST))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(report);
    }

    @Test
    void explainsARefusal() throws Exception {
        when(report.handle("account-1", COMMAND))
                .thenThrow(new IdempotencyConflictException(), new MissionCompletedException());

        report(REQUEST).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_CONFLICT"));
        report(REQUEST).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("MISSION_COMPLETED"));
    }

    @Test
    void returnsOneIncidentToItsDriverAndToAnAdministrator() throws Exception {
        UUID unknown = UUID.randomUUID();
        when(incidents.detail("account-1", KEY)).thenReturn(INCIDENT);
        when(incidents.detail(KEY)).thenReturn(INCIDENT);
        when(incidents.detail("account-1", unknown)).thenThrow(new IncidentNotFoundException());

        mvc.perform(get("/api/drivers/me/incidents/" + KEY).principal(driver()))
                .andExpect(content().json(BODY, JsonCompareMode.STRICT));
        mvc.perform(get("/api/drivers/incidents/" + KEY))
                .andExpect(content().json(BODY, JsonCompareMode.STRICT));
        mvc.perform(get("/api/drivers/me/incidents/" + unknown).principal(driver()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("INCIDENT_NOT_FOUND"));
    }

    @Test
    void listsTheIncidentsOfTheDriver() throws Exception {
        when(incidents.list("account-1", 0, 1, DELIVERY))
                .thenReturn(new IncidentPage(List.of(INCIDENT), 0, 1, 1, 1));

        mvc.perform(get("/api/drivers/me/incidents").principal(driver())
                        .param("size", "1").param("deliveryId", DELIVERY.toString()))
                .andExpect(status().isOk())
                .andExpect(content().json("{\"content\":[" + BODY + "],\"page\":0,\"size\":1,"
                        + "\"totalElements\":1,\"totalPages\":1}", JsonCompareMode.STRICT));
    }

    @Test
    void listsTheIncidentsForAnAdministrator() throws Exception {
        when(incidents.list(new IncidentFilter(0, 20, null, DELIVERY)))
                .thenReturn(new IncidentPage(List.of(INCIDENT), 0, 20, 1, 1));

        mvc.perform(get("/api/drivers/incidents").param("deliveryId", DELIVERY.toString()))
                .andExpect(status().isOk())
                .andExpect(content().json("{\"content\":[" + BODY + "],\"page\":0,\"size\":20,"
                        + "\"totalElements\":1,\"totalPages\":1}", JsonCompareMode.STRICT));
        mvc.perform(get("/api/drivers/incidents").param("size", "101"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/drivers/incidents").param("driverId", "Omar"))
                .andExpect(status().isBadRequest());
    }
}
