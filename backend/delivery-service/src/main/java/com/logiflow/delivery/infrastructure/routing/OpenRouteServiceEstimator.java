package com.logiflow.delivery.infrastructure.routing;

import com.logiflow.delivery.domain.exception.routing.AddressNotResolvedException;
import com.logiflow.delivery.domain.exception.routing.DeliveryNotFeasibleException;
import com.logiflow.delivery.domain.exception.routing.RoutingServiceUnavailableException;
import com.logiflow.delivery.domain.model.valueobjects.location.Address;
import com.logiflow.delivery.domain.model.valueobjects.location.RouteEstimate;
import com.logiflow.delivery.domain.service.RouteEstimator;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;

// Only coordinates are sent to the provider, never addresses or contacts.
@Component
public class OpenRouteServiceEstimator
        implements RouteEstimator {

    private static final String DIRECTIONS_PATH =
            "/openrouteservice/v2/directions/driving-car";

    private static final String PICKUP = "pickup";
    private static final String DESTINATION = "destination";

    private static final int ROAD_RADIUS_METERS = 350;
    // Estimated margin: the provider duration looks optimistic in city traffic.
    private static final BigDecimal TRAFFIC_FACTOR = new BigDecimal("1.5");

    // Provider error codes.
    private static final int LIMIT_EXCEEDED = 2004;
    private static final int ROUTE_NOT_FOUND = 2009;
    private static final int POINT_NOT_FOUND = 2010;
    private static final int NO_ROUTE_BETWEEN_POINTS = 2016;

    private final RestClient restClient;
    private final String apiKey;

    public OpenRouteServiceEstimator(
            @Value("${routing.openrouteservice.base-url}") String baseUrl,
            @Value("${routing.openrouteservice.api-key}") String apiKey,
            @Value("${routing.openrouteservice.connect-timeout}") Duration connectTimeout,
            @Value("${routing.openrouteservice.read-timeout}") Duration readTimeout
    ) {
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(connectTimeout).build());
        requestFactory.setReadTimeout(readTimeout);

        this.apiKey = apiKey;
        this.restClient = RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(requestFactory)
                .build();
    }

    @Override
    public RouteEstimate estimate(Address pickup, Address destination) {

        Objects.requireNonNull(pickup, "pickup");
        Objects.requireNonNull(destination, "destination");

        requireCoordinates(pickup, PICKUP);
        requireCoordinates(destination, DESTINATION);

        if (pickup.latitude().compareTo(destination.latitude()) == 0
                && pickup.longitude().compareTo(destination.longitude()) == 0) {
            throw new DeliveryNotFeasibleException(
                    "Pickup and destination must be different places.");
        }

        if (apiKey.isBlank()) {
            throw new RoutingServiceUnavailableException(
                    "The routing service is not configured.");
        }

        return route(pickup, destination);
    }

    private static void requireCoordinates(Address address, String point) {
        if (!address.hasCoordinates()) {
            throw new AddressNotResolvedException(point);
        }
    }

    private RouteEstimate route(Address from, Address to) {

        ResponseEntity<JsonNode> response = send(restClient.post()
                .uri(DIRECTIONS_PATH)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of(
                        "coordinates", List.of(
                                List.of(from.longitude(), from.latitude()),
                                List.of(to.longitude(), to.latitude())),
                        "radiuses", List.of(ROAD_RADIUS_METERS, ROAD_RADIUS_METERS)
                )));

        if (response.getStatusCode().isError()) {
            throw routeError(response);
        }

        JsonNode summary = body(response).path("routes").path(0).path("summary");
        JsonNode distance = summary.path("distance");
        JsonNode duration = summary.path("duration");

        if (!distance.isNumber() || !duration.isNumber()) {
            throw unavailable(response);
        }

        return RouteEstimate.of(from, to, distance.decimalValue(),
                duration.decimalValue().multiply(TRAFFIC_FACTOR));
    }

    private static RuntimeException routeError(ResponseEntity<JsonNode> response) {

        JsonNode error = body(response).path("error");

        return switch (error.path("code").asInt(0)) {
            case ROUTE_NOT_FOUND, NO_ROUTE_BETWEEN_POINTS, LIMIT_EXCEEDED ->
                    new DeliveryNotFeasibleException(
                            "No road trip links the pickup and the destination.");
            case POINT_NOT_FOUND ->
                    new AddressNotResolvedException(
                            unreachablePoint(error.path("message").asString("")));
            default -> unavailable(response);
        };
    }

    // The provider names the point by its index in the request.
    private static String unreachablePoint(String message) {
        if (message.contains("coordinate 0")) {
            return PICKUP;
        }
        return message.contains("coordinate 1")
                ? DESTINATION
                : PICKUP + " or " + DESTINATION;
    }

    private ResponseEntity<JsonNode> send(RestClient.RequestHeadersSpec<?> request) {
        try {
            return request
                    .header(HttpHeaders.AUTHORIZATION, apiKey)
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .onStatus(HttpStatusCode::isError, (sent, received) -> {
                        // Error bodies carry the provider code and are read by the caller.
                    })
                    .toEntity(JsonNode.class);
        } catch (RestClientException exception) {
            throw new RoutingServiceUnavailableException(
                    "The routing service did not answer correctly.", exception);
        }
    }

    private static JsonNode body(ResponseEntity<JsonNode> response) {
        if (response.getBody() == null) {
            throw unavailable(response);
        }
        return response.getBody();
    }

    private static RoutingServiceUnavailableException unavailable(
            ResponseEntity<JsonNode> response
    ) {
        return new RoutingServiceUnavailableException(
                "The routing service returned an unusable response: HTTP "
                        + response.getStatusCode().value());
    }
}
