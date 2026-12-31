package com.logiflow.driver.infrastructure.persistence.mission;

import com.logiflow.driver.domain.model.mission.Mission;
import com.logiflow.driver.domain.model.route.Route;
import com.logiflow.driver.domain.model.route.RouteStop;
import com.logiflow.driver.domain.model.route.StopType;
import com.logiflow.driver.domain.repository.route.RouteStore;
import com.logiflow.driver.domain.service.assignment.DeliveryJob;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcRouteStore implements RouteStore {

    private static final String SELECT_CURRENT = """
            SELECT r.ROUTE_REFERENCE
            FROM ROUTES r
            JOIN ROUTE_STOPS s ON s.ROUTE_REFERENCE = r.ROUTE_REFERENCE
            WHERE r.DRIVER_ID = ?
            GROUP BY r.ROUTE_REFERENCE, r.ROUTE_DATE
            HAVING COUNT(*) > COUNT(s.COMPLETED_AT)
               AND (r.ROUTE_DATE >= ? OR COUNT(s.COMPLETED_AT) > 0)
            ORDER BY r.ROUTE_DATE, r.ROUTE_REFERENCE
            FETCH FIRST 1 ROW ONLY
            """;

    // One statement, so the version always matches the stops.
    // The outer joins keep a route whose stops were all removed.
    private static final String SELECT_ROUTE = """
            SELECT
                r.ROUTE_DATE AS PLANNED_DATE,
                r.ROUTE_VERSION,
                s.STOP_RANK,
                s.STOP_TYPE,
                s.DISTANCE_KM,
                s.ESTIMATED_ARRIVAL_AT,
                s.COMPLETED_AT,
                m.*
            FROM ROUTES r
            LEFT JOIN ROUTE_STOPS s ON s.ROUTE_REFERENCE = r.ROUTE_REFERENCE
            LEFT JOIN MISSIONS m ON m.MISSION_ID = s.MISSION_ID
            WHERE r.DRIVER_ID = ?
              AND r.ROUTE_REFERENCE = ?
            ORDER BY s.STOP_RANK
            """;

    private final JdbcTemplate jdbcTemplate;

    public JdbcRouteStore(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public Optional<Route> findCurrent(UUID driverId, LocalDate today) {
        return jdbcTemplate.queryForList(SELECT_CURRENT, String.class,
                        driverId.toString(), Date.valueOf(today)).stream().findFirst()
                .flatMap(reference -> find(driverId, reference));
    }

    @Override
    public Optional<Route> find(UUID driverId, String reference) {
        return Optional.ofNullable(jdbcTemplate.query(SELECT_ROUTE,
                resultSet -> resultSet.next() ? mapRoute(resultSet, reference) : null,
                driverId.toString(), reference));
    }

    @Override
    public Optional<Route> findById(UUID routeId) {
        return jdbcTemplate.query(
                        "SELECT DRIVER_ID, ROUTE_REFERENCE FROM ROUTES WHERE ROUTE_ID = ?",
                        (row, index) -> find(UUID.fromString(row.getString(1)), row.getString(2)),
                        routeId.toString())
                .stream().findFirst().flatMap(route -> route);
    }

    private static Route mapRoute(ResultSet resultSet, String reference) throws SQLException {

        LocalDate date = resultSet.getDate("PLANNED_DATE").toLocalDate();
        int version = resultSet.getInt("ROUTE_VERSION");
        List<RouteStop> stops = new ArrayList<>();

        do {
            if (resultSet.getString("STOP_TYPE") != null) {
                stops.add(mapStop(resultSet));
            }
        } while (resultSet.next());

        return new Route(reference, date, version, List.copyOf(stops));
    }

    private static RouteStop mapStop(ResultSet resultSet) throws SQLException {

        StopType type = StopType.valueOf(resultSet.getString("STOP_TYPE"));

        Mission.Stop place = switch (type) {
            case PICKUP -> JdbcMissionStore.mapStop(resultSet, "PICKUP");
            case DROP_OFF -> JdbcMissionStore.mapStop(resultSet, "DESTINATION");
            case RETURN -> {
                Instant from = JdbcMissionStore.instant(resultSet, "RETURN_REQUIRED_AT");
                yield new Mission.Stop(JdbcMissionStore.mapAddress(resultSet, "RETURN"),
                        new Mission.TimeWindow(from, DeliveryJob.endOfDay(from)));
            }
        };
        return new RouteStop(
                resultSet.getInt("STOP_RANK"),
                type,
                UUID.fromString(resultSet.getString("DELIVERY_ID")),
                resultSet.getString("DELIVERY_REFERENCE"),
                place,
                resultSet.getBigDecimal("PARCEL_WEIGHT_KG"),
                resultSet.getBigDecimal("PARCEL_VOLUME_M3"),
                JdbcMissionStore.instant(resultSet, "ACKNOWLEDGED_AT") != null,
                resultSet.getBigDecimal("DISTANCE_KM"),
                JdbcMissionStore.instant(resultSet, "ESTIMATED_ARRIVAL_AT"),
                JdbcMissionStore.instant(resultSet, "COMPLETED_AT"));
    }
}
