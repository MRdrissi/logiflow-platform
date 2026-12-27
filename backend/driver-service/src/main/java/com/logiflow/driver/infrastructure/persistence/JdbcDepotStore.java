package com.logiflow.driver.infrastructure.persistence;

import com.logiflow.driver.domain.model.Depot;
import com.logiflow.driver.domain.repository.DepotStore;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

@Repository
public class JdbcDepotStore implements DepotStore {

    private static final String SELECT = """
            SELECT
                CODE AS DEPOT_CODE,
                NAME AS DEPOT_NAME,
                CITY AS DEPOT_CITY,
                LATITUDE,
                LONGITUDE
            FROM DEPOTS
            """;

    private final JdbcTemplate jdbcTemplate;

    public JdbcDepotStore(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public List<Depot> findAll() {
        return jdbcTemplate.query(SELECT + "ORDER BY CODE",
                (resultSet, rowNumber) -> mapDepot(resultSet));
    }

    @Override
    public Optional<Depot> find(String code) {
        return jdbcTemplate.query(SELECT + "WHERE CODE = ?",
                (resultSet, rowNumber) -> mapDepot(resultSet), code).stream().findFirst();
    }

    static Depot mapDepot(ResultSet resultSet) throws SQLException {
        return new Depot(
                resultSet.getString("DEPOT_CODE"),
                resultSet.getString("DEPOT_NAME"),
                resultSet.getString("DEPOT_CITY"),
                resultSet.getBigDecimal("LATITUDE"),
                resultSet.getBigDecimal("LONGITUDE")
        );
    }
}
