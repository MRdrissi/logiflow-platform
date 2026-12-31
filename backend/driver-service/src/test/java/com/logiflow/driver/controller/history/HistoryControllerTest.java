package com.logiflow.driver.controller.history;

import com.logiflow.driver.application.query.history.HistoryQueries;
import com.logiflow.driver.controller.error.ApiExceptionHandler;
import com.logiflow.driver.domain.exception.mission.MissionNotFoundException;
import com.logiflow.driver.domain.model.history.HistoryDetail;
import com.logiflow.driver.domain.model.history.HistoryEntry;
import com.logiflow.driver.domain.model.history.HistoryOutcome;
import com.logiflow.driver.domain.model.incident.IncidentReason;
import com.logiflow.driver.domain.model.mission.Mission;
import com.logiflow.driver.domain.model.transfer.Transfer;
import com.logiflow.driver.domain.repository.history.HistoryFilter;
import com.logiflow.driver.dto.history.HistoryPage;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static com.logiflow.driver.DriverFixtures.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class HistoryControllerTest {

    // The examples of the contract, section 6.25.
    private static final String PAGE_BODY = """
            {
              "content": [
                {
                  "type": "DELIVERY",
                  "deliveryId": "a18a512b-7f91-44ac-8f07-c5e29e2db311",
                  "reference": "LF-20270110-0042",
                  "outcome": "COMPLETED",
                  "endedAt": "2027-01-11T11:04:00Z",
                  "route": { "reference": "RT-038", "date": "2027-01-11" },
                  "pickupCity": "Rabat",
                  "destinationCity": "Salé",
                  "completedStops": null
                },
                {
                  "type": "ROUTE",
                  "deliveryId": null,
                  "reference": "RT-036",
                  "outcome": "COMPLETED",
                  "endedAt": "2027-01-09T16:20:00Z",
                  "route": { "reference": "RT-036", "date": "2027-01-09" },
                  "pickupCity": null,
                  "destinationCity": null,
                  "completedStops": 4
                }
              ],
              "page": 0,
              "size": 20,
              "totalElements": 2,
              "totalPages": 1
            }
            """;

    private static final String DETAIL_BODY = """
            {
              "deliveryId": "a18a512b-7f91-44ac-8f07-c5e29e2db311",
              "reference": "LF-20270110-0042",
              "outcome": "TRANSFERRED",
              "endedAt": "2027-01-11T10:31:00Z",
              "route": { "reference": "RT-032", "date": "2027-01-11" },
              "pickupCity": "Rabat",
              "destinationCity": "Salé",
              "incidents": [
                {
                  "incidentId": "4c1d7e2a-9b35-4f60-8a17-2e6d5c0b9f38",
                  "reference": "INC-014",
                  "reason": "VEHICLE_BREAKDOWN",
                  "reportedAt": "2027-01-11T10:20:00Z"
                }
              ],
              "transfer": {
                "incidentReference": "INC-014",
                "role": "SENDER",
                "from": { "firstName": "Omar", "lastName": "Idrissi", "routeReference": "RT-032" },
                "to": { "firstName": "Sara", "lastName": "Amrani", "routeReference": "RT-041" },
                "receivedAt": "2027-01-11T10:31:00Z"
              }
            }
            """;

    private final HistoryQueries history = mock(HistoryQueries.class);

    private final MockMvc mvc = MockMvcBuilders
            .standaloneSetup(new HistoryController(history))
            .setControllerAdvice(new ApiExceptionHandler(Clock.fixed(NOW, ZoneOffset.UTC)))
            .build();

    private ResultActions call(String path) throws Exception {

        Jwt token = Jwt.withTokenValue("token")
                .header("alg", "none").subject("account-1").build();

        return mvc.perform(get("/api/drivers/me/history" + path)
                .principal(new JwtAuthenticationToken(token)));
    }

    @Test
    void combinesTheFiltersAndReturnsTheContractBody() throws Exception {
        var delivery = new HistoryEntry(HistoryEntry.Type.DELIVERY, MISSION.deliveryId(),
                MISSION.reference(), HistoryOutcome.COMPLETED, Instant.parse("2027-01-11T11:04:00Z"),
                MISSION.route(), "Rabat", "Salé", null);
        var route = new HistoryEntry(HistoryEntry.Type.ROUTE, null, "RT-036",
                HistoryOutcome.COMPLETED, Instant.parse("2027-01-09T16:20:00Z"),
                new Mission.Route("RT-036", LocalDate.of(2027, 1, 9)), null, null, 4);
        when(history.list("account-1", new HistoryFilter(0, 20, "0042", LocalDate.of(2027, 1, 1),
                LocalDate.of(2027, 1, 31), HistoryOutcome.COMPLETED)))
                .thenReturn(new HistoryPage(List.of(delivery, route), 0, 20, 2, 1));

        call("?search=0042&from=2027-01-01&to=2027-01-31&outcome=COMPLETED")
                .andExpect(status().isOk())
                .andExpect(content().json(PAGE_BODY, JsonCompareMode.STRICT));
    }

    @Test
    void returnsTheIncidentsAndTheTransferOfADelivery() throws Exception {
        Instant received = Instant.parse("2027-01-11T10:31:00Z");
        when(history.detail("account-1", MISSION.deliveryId())).thenReturn(new HistoryDetail(
                MISSION.deliveryId(), MISSION.reference(), HistoryOutcome.TRANSFERRED, received,
                new Mission.Route("RT-032", MISSION.route().date()), "Rabat", "Salé",
                List.of(new HistoryDetail.ReportedIncident(
                        UUID.fromString("4c1d7e2a-9b35-4f60-8a17-2e6d5c0b9f38"), "INC-014",
                        IncidentReason.VEHICLE_BREAKDOWN, Instant.parse("2027-01-11T10:20:00Z"))),
                new HistoryDetail.CompletedTransfer("INC-014", Transfer.Role.SENDER,
                        new Transfer.Party("Omar", "Idrissi", "RT-032"),
                        new Transfer.Party("Sara", "Amrani", "RT-041"), received)));

        call("/" + MISSION.deliveryId()).andExpect(status().isOk())
                .andExpect(content().json(DETAIL_BODY, JsonCompareMode.STRICT));
    }

    @Test
    void hidesTheDeliveryOfAnotherDriver() throws Exception {
        when(history.detail("account-1", MISSION.deliveryId()))
                .thenThrow(new MissionNotFoundException());

        call("/" + MISSION.deliveryId()).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("MISSION_NOT_FOUND"));
    }

    @Test
    void refusesInvalidFilters() throws Exception {
        for (String query : List.of("?size=0", "?size=101", "?page=-1", "?outcome=LOST",
                "?from=yesterday", "?from=2027-01-31&to=2027-01-01", "?to=9999-01-01",
                "?search=" + "a".repeat(101))) {
            call(query).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        }
        verifyNoInteractions(history);
    }
}
