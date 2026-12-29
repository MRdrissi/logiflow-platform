package com.logiflow.driver.integration.routing;

import com.logiflow.driver.domain.service.planning.TravelEstimator.Position;
import com.logiflow.driver.infrastructure.routing.OpenRouteServiceTravel;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

// Calls the real provider. Run it locally with a personal key.
@EnabledIfEnvironmentVariable(named = "OPENROUTESERVICE_API_KEY", matches = ".+")
class OpenRouteServiceTravelIT {

    @Test
    void readsTheRoadBetweenRabatAndSale() {
        var rabat = new Position(new BigDecimal("34.016"), new BigDecimal("-6.835"));
        var sale = new Position(new BigDecimal("34.038"), new BigDecimal("-6.807"));
        var leg = new OpenRouteServiceTravel("https://api.heigit.org",
                System.getenv("OPENROUTESERVICE_API_KEY"), Duration.ofSeconds(5), Duration.ofSeconds(10))
                .estimate(List.of(rabat, sale)).between(rabat, sale);

        System.out.println(leg);

        assertNotEquals(rabat.approximateLegTo(sale), leg);
        assertTrue(leg.kilometers() > 1 && leg.kilometers() < 30);
        assertTrue(leg.seconds() > 60 && leg.seconds() < 5400);
    }
}
