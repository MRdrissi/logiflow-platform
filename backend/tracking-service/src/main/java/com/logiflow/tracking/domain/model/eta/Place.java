package com.logiflow.tracking.domain.model.eta;

import com.logiflow.tracking.domain.model.Position;

public record Place(double latitude, double longitude) {

    private static final double EARTH_RADIUS_METERS = 6_371_000;
    private static final double ROAD_FACTOR = 1.3;
    private static final double METERS_PER_SECOND = 30 / 3.6;

    public static Place of(Position position) {
        return new Place(position.latitude().doubleValue(), position.longitude().doubleValue());
    }

    public double metersTo(Place other) {
        double latitudes = Math.toRadians(other.latitude - latitude);
        double longitudes = Math.toRadians(other.longitude - longitude);
        double half = Math.pow(Math.sin(latitudes / 2), 2)
                + Math.cos(Math.toRadians(latitude)) * Math.cos(Math.toRadians(other.latitude))
                * Math.pow(Math.sin(longitudes / 2), 2);
        return 2 * EARTH_RADIUS_METERS * Math.asin(Math.sqrt(half));
    }

    // Same approximation as the driver service when the roads are unknown.
    public double approximateSecondsTo(Place other) {
        return metersTo(other) * ROAD_FACTOR / METERS_PER_SECOND;
    }
}
