package com.logiflow.delivery.integration.quote;

import com.logiflow.delivery.DeliveryFixtures;
import com.logiflow.delivery.domain.model.valueobjects.location.RouteEstimate;
import com.logiflow.delivery.infrastructure.routing.OpenRouteServiceEstimator;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.math.BigDecimal;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertTrue;

// Calls the real provider. Run it locally with a personal key.
@EnabledIfEnvironmentVariable(named = "OPENROUTESERVICE_API_KEY", matches = ".+")
class OpenRouteServiceEstimatorIT {

    @Test
    void estimatesATripFromRabatToSale() {
        RouteEstimate estimate = new OpenRouteServiceEstimator(
                "https://api.heigit.org", System.getenv("OPENROUTESERVICE_API_KEY"),
                Duration.ofSeconds(2), Duration.ofSeconds(5)
        ).estimate(DeliveryFixtures.PICKUP.address(), DeliveryFixtures.DESTINATION.address());

        System.out.println(estimate);

        assertTrue(estimate.distanceKm().compareTo(BigDecimal.ONE) > 0
                && estimate.distanceKm().compareTo(BigDecimal.valueOf(30)) < 0);
        assertTrue(estimate.durationMinutes() > 0 && estimate.durationMinutes() < 90);
    }
}
