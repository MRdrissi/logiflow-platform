package com.logiflow.api.persistence;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class PersistenceValidationRepository {

    private final JdbcTemplate jdbcTemplate;

    public PersistenceValidationRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public long insert(String status) {
        Long id = jdbcTemplate.queryForObject(
                "SELECT persistence_validation_seq.NEXTVAL FROM dual",
                Long.class
        );

        jdbcTemplate.update(
                """
                INSERT INTO persistence_validation (id, status)
                VALUES (?, ?)
                """,
                id,
                status
        );

        return id;
    }

    public String findStatusById(long id) {
        return jdbcTemplate.queryForObject(
                """
                SELECT status
                FROM persistence_validation
                WHERE id = ?
                """,
                String.class,
                id
        );
    }

    public int updateStatus(long id, String status) {
        return jdbcTemplate.update(
                """
                UPDATE persistence_validation
                SET status = ?
                WHERE id = ?
                """,
                status,
                id
        );
    }
}