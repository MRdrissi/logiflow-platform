package com.logiflow.tracking.infrastructure.routing;

import com.logiflow.tracking.domain.model.eta.Place;
import com.logiflow.tracking.infrastructure.routing.Itinerary.Leg;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import tools.jackson.databind.JsonNode;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

// Only coordinates are sent to the provider, never addresses or contacts.
@Component
class OpenRouteServiceDirections {

    // Limit of the provider, the position of the driver included.
    static final int MAX_PLACES = 50;

    private static final String PATH = "/openrouteservice/v2/directions/driving-car";
    private static final int ROAD_RADIUS_METERS = 350;
    // Same margin for the city traffic as in the other services.
    private static final double TRAFFIC_FACTOR = 1.5;

    private final RestClient restClient;
    private final String apiKey;

    OpenRouteServiceDirections(
            @Value("${routing.openrouteservice.base-url}") String baseUrl,
            @Value("${routing.openrouteservice.api-key}") String apiKey,
            @Value("${routing.openrouteservice.connect-timeout}") Duration connectTimeout,
            @Value("${routing.openrouteservice.read-timeout}") Duration readTimeout
    ) {
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(connectTimeout).build());
        requestFactory.setReadTimeout(readTimeout);
        this.apiKey = apiKey;
        this.restClient = RestClient.builder().baseUrl(baseUrl).requestFactory(requestFactory).build();
    }

    boolean configured() {
        return !apiKey.isBlank();
    }

    // Throws when the answer cannot be used.
    List<Leg> legs(List<Place> places) {
        JsonNode body = restClient.post().uri(PATH)
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON)
                .header(HttpHeaders.AUTHORIZATION, apiKey)
                .body(Map.of(
                        "coordinates", places.stream()
                                .map(place -> List.of(place.longitude(), place.latitude())).toList(),
                        "radiuses", Collections.nCopies(places.size(), ROAD_RADIUS_METERS)))
                .retrieve().body(JsonNode.class);
        return read(body, places);
    }

    static List<Leg> read(JsonNode body, List<Place> places) {
        JsonNode route = body == null ? null : body.path("routes").path(0);
        if (route == null || route.path("segments").size() != places.size() - 1
                || route.path("way_points").size() != places.size()
                || !route.path("geometry").isString()) {
            throw new IllegalStateException("Unusable itinerary");
        }
        List<Place> line = decode(route.path("geometry").stringValue());
        List<Leg> legs = new ArrayList<>();
        for (int i = 1; i < places.size(); i++) {
            JsonNode duration = route.path("segments").path(i - 1).path("duration");
            int from = route.path("way_points").path(i - 1).asInt(-1);
            int to = route.path("way_points").path(i).asInt(-1);
            if (!duration.isNumber() || from < 0 || to < from || to >= line.size()) {
                throw new IllegalStateException("Unusable itinerary");
            }
            legs.add(new Leg(places.get(i - 1), places.get(i), duration.doubleValue() * TRAFFIC_FACTOR,
                    List.copyOf(line.subList(from, to + 1))));
        }
        return List.copyOf(legs);
    }

    // Encoded polyline: differences of latitude and longitude, with five decimals.
    private static List<Place> decode(String encoded) {
        List<Place> places = new ArrayList<>();
        int[] sums = new int[2];
        int axis = 0;
        int value = 0;
        int shift = 0;
        for (char character : encoded.toCharArray()) {
            int bits = character - 63;
            value |= (bits & 0x1f) << shift;
            shift += 5;
            if (bits < 0x20) {
                sums[axis] += (value & 1) == 1 ? ~(value >> 1) : value >> 1;
                if (axis == 1) {
                    places.add(new Place(sums[0] / 1e5, sums[1] / 1e5));
                }
                axis = 1 - axis;
                value = 0;
                shift = 0;
            }
        }
        return places;
    }
}
