package com.logiflow.driver.infrastructure.routing;

import com.logiflow.driver.domain.service.planning.TravelEstimator;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.JsonNode;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

// One request for all the legs. Only coordinates are sent to the provider.
@Component
public class OpenRouteServiceTravel implements TravelEstimator {

    private static final Logger LOG = LoggerFactory.getLogger(OpenRouteServiceTravel.class);
    private static final String MATRIX_PATH = "/openrouteservice/v2/matrix/driving-car";
    // The provider accepts 3,500 pairs per request.
    private static final int MAX_POSITIONS = 50;
    // Same traffic margin as the quotes of the delivery service.
    private static final double TRAFFIC_FACTOR = 1.5;

    private final RestClient restClient;
    private final String apiKey;

    public OpenRouteServiceTravel(
            @Value("${routing.openrouteservice.base-url}") String baseUrl,
            @Value("${routing.openrouteservice.api-key}") String apiKey,
            @Value("${routing.openrouteservice.connect-timeout}") Duration connectTimeout,
            @Value("${routing.openrouteservice.read-timeout}") Duration readTimeout
    ) {
        var requestFactory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(connectTimeout).build());
        requestFactory.setReadTimeout(readTimeout);
        this.apiKey = apiKey;
        this.restClient = RestClient.builder().baseUrl(baseUrl).requestFactory(requestFactory).build();
    }

    private record Pair(Position from, Position to) {}

    @Override
    public Travel estimate(Collection<Position> positions) {
        var legs = roadLegs(positions.stream().distinct().toList());
        return (from, to) -> {
            if (from.equals(to)) return new Leg(0, 0);
            var leg = legs.get(new Pair(from, to));
            return leg == null ? from.approximateLegTo(to) : leg;
        };
    }

    private Map<Pair, Leg> roadLegs(List<Position> positions) {
        if (positions.size() < 2) return Map.of();
        if (apiKey.isBlank() || positions.size() > MAX_POSITIONS) {
            LOG.warn("Approximate distances used: {}", apiKey.isBlank()
                    ? "the routing service is not configured" : "too many positions");
            return Map.of();
        }
        try {
            return read(positions, restClient.post().uri(MATRIX_PATH)
                    .header(HttpHeaders.AUTHORIZATION, apiKey)
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .body(Map.of(
                            "locations", positions.stream()
                                    .map(p -> List.of(p.longitude(), p.latitude())).toList(),
                            "metrics", List.of("distance", "duration"),
                            "units", "m"))
                    .retrieve().body(JsonNode.class));
        } catch (RestClientException exception) {
            LOG.warn("Approximate distances used: the routing service did not answer correctly ({})",
                    exception.getClass().getSimpleName());
            return Map.of();
        }
    }

    // The provider returns null for two points without a road between them.
    private static Map<Pair, Leg> read(List<Position> positions, JsonNode body) {
        Map<Pair, Leg> legs = new HashMap<>();
        int missing = 0;
        for (int i = 0; i < positions.size(); i++) {
            for (int j = 0; j < positions.size(); j++) {
                if (i == j) continue;
                JsonNode meters = cell(body, "distances", i, j);
                JsonNode seconds = cell(body, "durations", i, j);
                if (meters != null && seconds != null) {
                    legs.put(new Pair(positions.get(i), positions.get(j)), new Leg(
                            meters.doubleValue() / 1000,
                            (long) Math.ceil(seconds.doubleValue() * TRAFFIC_FACTOR)));
                } else {
                    missing++;
                }
            }
        }
        if (missing > 0) {
            LOG.warn("Approximate distances used: {} legs missing from the routing answer", missing);
        }
        return legs;
    }

    private static JsonNode cell(JsonNode body, String table, int row, int column) {
        if (body == null) return null;
        JsonNode value = body.path(table).path(row).path(column);
        return value.isNumber() && value.doubleValue() >= 0 ? value : null;
    }
}
