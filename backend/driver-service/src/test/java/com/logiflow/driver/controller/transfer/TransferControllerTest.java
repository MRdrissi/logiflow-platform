package com.logiflow.driver.controller.transfer;

import com.logiflow.driver.DriverFixtures;
import com.logiflow.driver.application.command.transfer.TransferHandler;
import com.logiflow.driver.application.query.transfer.TransferQueries;
import com.logiflow.driver.controller.error.ApiExceptionHandler;
import com.logiflow.driver.domain.exception.driver.DriverNotFoundException;
import com.logiflow.driver.domain.exception.route.RouteUpdateNotAcknowledgedException;
import com.logiflow.driver.domain.exception.transfer.HandoverNotConfirmedException;
import com.logiflow.driver.domain.exception.transfer.TransferNotFoundException;
import com.logiflow.driver.domain.exception.transfer.TransferWithoutReceiverException;
import com.logiflow.driver.domain.model.mission.Mission;
import com.logiflow.driver.domain.model.transfer.Transfer;

import org.junit.jupiter.api.Test;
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

import static com.logiflow.driver.DriverFixtures.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class TransferControllerTest {

    private static final Transfer.Party OMAR = new Transfer.Party("Omar", "Idrissi", "RT-032");
    private static final Transfer.Party SARA = new Transfer.Party("Sara", "Amrani", "RT-041");
    private static final Mission.Address MEETING_POINT = new Mission.Address("Meeting point INC-014",
            "Rabat", null, "MA", new BigDecimal("34.01"), new BigDecimal("-6.85"));

    private final TransferQueries transfers = mock(TransferQueries.class);
    private final TransferHandler confirmations = mock(TransferHandler.class);

    private final MockMvc mvc = MockMvcBuilders
            .standaloneSetup(new TransferController(transfers, confirmations))
            .setControllerAdvice(new ApiExceptionHandler(Clock.fixed(NOW, ZoneOffset.UTC)))
            .build();

    private static Transfer transfer(
            Transfer.Status status, Transfer.Party to, Mission.Address meetingPoint
    ) {
        return new Transfer(MISSION.deliveryId(), MISSION.reference(), "INC-014", Transfer.Role.SENDER,
                status, OMAR, to, meetingPoint, MISSION.parcel(), Instant.parse("2027-01-11T10:21:00Z"),
                null, null, null);
    }

    private static JwtAuthenticationToken account() {
        return new JwtAuthenticationToken(Jwt.withTokenValue("token")
                .header("alg", "none").subject("account-1").build());
    }

    private ResultActions call() throws Exception {
        return mvc.perform(get("/api/drivers/me/transfers").principal(account()));
    }

    private ResultActions confirm(String action) throws Exception {
        return mvc.perform(post("/api/drivers/me/transfers/{id}/{action}", MISSION.deliveryId(), action)
                .principal(account()));
    }

    @Test
    void returnsTheTransferAfterEachConfirmation() throws Exception {
        Instant at = Instant.parse("2027-01-11T11:09:00Z");
        when(confirmations.confirmHandover("account-1", MISSION.deliveryId()))
                .thenReturn(DriverFixtures.transfer(Transfer.Role.SENDER, at, null));
        when(confirmations.confirmReceipt("account-1", MISSION.deliveryId()))
                .thenReturn(DriverFixtures.transfer(Transfer.Role.RECEIVER, at, at.plusSeconds(60)));

        confirm("confirm-handover").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("AWAITING_RECEIPT"))
                .andExpect(jsonPath("$.handedOverAt").value("2027-01-11T11:09:00Z"));
        confirm("confirm-receipt").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.receivedAt").value("2027-01-11T11:10:00Z"));
    }

    @Test
    void refusesAConfirmationWithTheCodeOfTheContract() throws Exception {
        when(confirmations.confirmHandover("account-1", MISSION.deliveryId()))
                .thenThrow(new TransferWithoutReceiverException());
        when(confirmations.confirmReceipt("account-1", MISSION.deliveryId()))
                .thenThrow(new HandoverNotConfirmedException())
                .thenThrow(new RouteUpdateNotAcknowledgedException())
                .thenThrow(new TransferNotFoundException());

        confirm("confirm-handover").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TRANSFER_WITHOUT_RECEIVER"));
        confirm("confirm-receipt").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("HANDOVER_NOT_CONFIRMED"));
        confirm("confirm-receipt").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROUTE_UPDATE_NOT_ACKNOWLEDGED"));
        confirm("confirm-receipt").andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TRANSFER_NOT_FOUND"));
    }

    @Test
    void returnsTheContractBody() throws Exception {
        when(transfers.pending("account-1")).thenReturn(
                List.of(transfer(Transfer.Status.AWAITING_HANDOVER, SARA, MEETING_POINT)));

        call().andExpect(status().isOk()).andExpect(content().json("""
                [
                  {
                    "deliveryId": "a18a512b-7f91-44ac-8f07-c5e29e2db311",
                    "deliveryReference": "LF-20270110-0042",
                    "incidentReference": "INC-014",
                    "role": "SENDER",
                    "status": "AWAITING_HANDOVER",
                    "from": {
                      "firstName": "Omar",
                      "lastName": "Idrissi",
                      "routeReference": "RT-032"
                    },
                    "to": {
                      "firstName": "Sara",
                      "lastName": "Amrani",
                      "routeReference": "RT-041"
                    },
                    "meetingPoint": {
                      "street": "Meeting point INC-014",
                      "city": "Rabat",
                      "postalCode": null,
                      "countryCode": "MA",
                      "latitude": 34.01,
                      "longitude": -6.85
                    },
                    "parcel": {
                      "category": "DOCUMENTS",
                      "weightKg": 0.5,
                      "fragile": false
                    },
                    "openedAt": "2027-01-11T10:21:00Z",
                    "handedOverAt": null,
                    "receivedAt": null,
                    "resumedAt": null
                  }
                ]
                """, JsonCompareMode.STRICT));
    }

    @Test
    void keepsTheMissingDriverAsNull() throws Exception {
        when(transfers.pending("account-1")).thenReturn(
                List.of(transfer(Transfer.Status.AWAITING_DRIVER, null, null)));

        call().andExpect(status().isOk())
                .andExpect(jsonPath("$[0].status").value("AWAITING_DRIVER"))
                .andExpect(jsonPath("$[0].to").value((Object) null))
                .andExpect(jsonPath("$[0].meetingPoint").value((Object) null));
    }

    @Test
    void refusesAnAccountWithoutADriver() throws Exception {
        when(transfers.pending("account-1")).thenThrow(new DriverNotFoundException());

        call().andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("DRIVER_NOT_FOUND"));
    }
}
