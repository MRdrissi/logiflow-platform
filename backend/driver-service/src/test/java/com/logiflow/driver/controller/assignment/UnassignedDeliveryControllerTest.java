package com.logiflow.driver.controller.assignment;

import com.logiflow.driver.controller.error.ApiExceptionHandler;
import com.logiflow.driver.domain.model.assignment.UnassignedDelivery;
import com.logiflow.driver.domain.repository.assignment.UnassignedDeliveryStore;

import org.junit.jupiter.api.Test;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Clock;
import java.time.ZoneOffset;
import java.util.List;

import static com.logiflow.driver.DriverFixtures.MISSION;
import static com.logiflow.driver.DriverFixtures.NOW;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class UnassignedDeliveryControllerTest {

    @Test
    void returnsTheContractBody() throws Exception {
        var deliveries = mock(UnassignedDeliveryStore.class);
        var clock = Clock.fixed(NOW, ZoneOffset.UTC);
        when(deliveries.findAll(NOW)).thenReturn(List.of(new UnassignedDelivery(
                MISSION.deliveryId(), MISSION.reference(), "Rabat",
                MISSION.pickup().timeWindow(), NOW, false)));

        MockMvcBuilders.standaloneSetup(new UnassignedDeliveryController(deliveries, clock))
                .setControllerAdvice(new ApiExceptionHandler(clock)).build()
                .perform(get("/api/drivers/unassigned-deliveries"))
                .andExpect(status().isOk())
                .andExpect(content().json("""
                        [
                          {
                            "deliveryId": "a18a512b-7f91-44ac-8f07-c5e29e2db311",
                            "reference": "LF-20270110-0042",
                            "pickupCity": "Rabat",
                            "pickupWindow": {
                              "startAt": "2027-01-11T09:45:00Z",
                              "endAt": "2027-01-11T10:15:00Z"
                            },
                            "waitingSince": "2027-01-10T12:00:00Z",
                            "pickupMissed": false
                          }
                        ]
                        """, JsonCompareMode.STRICT));
    }
}
