package com.logiflow.driver.controller.assignment;

import com.logiflow.driver.controller.error.ApiExceptionHandler;
import com.logiflow.driver.domain.model.assignment.DelayedReturn;
import com.logiflow.driver.domain.repository.assignment.DelayedReturnStore;

import org.junit.jupiter.api.Test;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Clock;
import java.time.ZoneOffset;
import java.util.List;

import static com.logiflow.driver.DriverFixtures.DRIVER_ID;
import static com.logiflow.driver.DriverFixtures.MISSION;
import static com.logiflow.driver.DriverFixtures.NOW;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class DelayedReturnControllerTest {

    @Test
    void returnsTheContractBody() throws Exception {
        var returns = mock(DelayedReturnStore.class);
        var clock = Clock.fixed(NOW, ZoneOffset.UTC);
        when(returns.findAll(NOW)).thenReturn(List.of(new DelayedReturn(
                MISSION.deliveryId(), MISSION.reference(), "Rabat",
                new DelayedReturn.Holder(DRIVER_ID, "Omar", "Idrissi"), NOW, 2, NOW.plusSeconds(1800))));

        MockMvcBuilders.standaloneSetup(new DelayedReturnController(returns, clock))
                .setControllerAdvice(new ApiExceptionHandler(clock)).build()
                .perform(get("/api/drivers/delayed-returns"))
                .andExpect(status().isOk())
                .andExpect(content().json("""
                        [
                          {
                            "deliveryId": "a18a512b-7f91-44ac-8f07-c5e29e2db311",
                            "reference": "LF-20270110-0042",
                            "city": "Rabat",
                            "driver": {
                              "driverId": "%s",
                              "firstName": "Omar",
                              "lastName": "Idrissi"
                            },
                            "requiredAt": "2027-01-10T12:00:00Z",
                            "failedAttempts": 2,
                            "nextAttemptAt": "2027-01-10T12:30:00Z"
                          }
                        ]
                        """.formatted(DRIVER_ID), JsonCompareMode.STRICT));
    }
}
