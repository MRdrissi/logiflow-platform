package com.logiflow.tracking.infrastructure.routing;

import com.logiflow.tracking.domain.model.eta.Place;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

// The answer of the provider, kept in memory: one leg per stop, with its line on the map.
record Itinerary(Instant requestedAt, List<Leg> legs) {

    private static final double METERS_PER_DEGREE = 111_195;

    Optional<Leg> to(Place stop) {
        return legs.stream().filter(leg -> leg.to().equals(stop)).findFirst();
    }

    Optional<Leg> between(Place from, Place to) {
        return legs.stream().filter(leg -> leg.from().equals(from) && leg.to().equals(to)).findFirst();
    }

    record Leg(Place from, Place to, double seconds, List<Place> path) {

        // The nearest point of the line, and what remains to drive after it.
        Progress progress(Place position) {
            double driven = 0;
            double nearest = Double.MAX_VALUE;
            double reached = 0;
            for (int i = 1; i < path.size(); i++) {
                Place start = path.get(i - 1);
                double length = start.metersTo(path.get(i));
                double ratio = projection(start, path.get(i), position);
                Place point = new Place(
                        start.latitude() + ratio * (path.get(i).latitude() - start.latitude()),
                        start.longitude() + ratio * (path.get(i).longitude() - start.longitude()));
                double distance = point.metersTo(position);
                if (distance < nearest) {
                    nearest = distance;
                    reached = driven + ratio * length;
                }
                driven += length;
            }
            return new Progress(nearest, driven == 0 ? 0 : seconds * (1 - reached / driven));
        }

        // On such short segments, the earth is flat.
        private static double projection(Place start, Place end, Place position) {
            double scale = Math.cos(Math.toRadians(start.latitude()));
            double x = (end.longitude() - start.longitude()) * scale * METERS_PER_DEGREE;
            double y = (end.latitude() - start.latitude()) * METERS_PER_DEGREE;
            double px = (position.longitude() - start.longitude()) * scale * METERS_PER_DEGREE;
            double py = (position.latitude() - start.latitude()) * METERS_PER_DEGREE;
            double square = x * x + y * y;
            return square == 0 ? 0 : Math.max(0, Math.min(1, (px * x + py * y) / square));
        }
    }

    record Progress(double metersAway, double remainingSeconds) {
    }
}
