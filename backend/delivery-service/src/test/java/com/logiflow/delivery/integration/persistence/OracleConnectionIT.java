package com.logiflow.delivery.integration.persistence;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationState;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.SQLException;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = "eureka.client.enabled=false"
)
class OracleConnectionIT {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private Flyway flyway;

    @Test
    void shouldConnectToOracle() {

        Integer result = jdbcTemplate.queryForObject(
                "SELECT 1 FROM dual",
                Integer.class
        );

        assertEquals(1, result);
    }

    @Test
    void shouldUseDeliverySchema() {

        String username = jdbcTemplate.queryForObject(
                "SELECT USER FROM dual",
                String.class
        );

        assertEquals("LOGIFLOW_DELIVERY", username);

        String schema = jdbcTemplate.queryForObject(
                "SELECT SYS_CONTEXT('USERENV', 'CURRENT_SCHEMA') FROM dual",
                String.class
        );

        assertEquals("LOGIFLOW_DELIVERY", schema);
    }

    @Test
    void shouldUseCorrectPdb() {

        String pdb = jdbcTemplate.queryForObject(
                "SELECT SYS_CONTEXT('USERENV', 'CON_NAME') FROM dual",
                String.class
        );

        assertEquals("FREEPDB1", pdb);
    }

    @Test
    void shouldHaveIndependentFlywayHistory() {

        Integer result = jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*)
                FROM user_tables
                WHERE table_name = 'FLYWAY_SCHEMA_HISTORY'
                """,
                Integer.class
        );

        assertEquals(1, result);

        assertTrue(
                Arrays.stream(flyway.info().applied())
                        .anyMatch(migration ->
                                migration.getVersion() != null
                                        && "1".equals(
                                        migration.getVersion().getVersion()
                                )
                                        && migration.getState() == MigrationState.SUCCESS
                        )
        );
    }

    @Test
    void shouldNotAccessApplicationSchema() {

        DataAccessException exception = assertThrows(
                DataAccessException.class,
                () -> jdbcTemplate.queryForObject(
                        """
                        SELECT COUNT(*)
                        FROM LOGIFLOW_APP.PERSISTENCE_VALIDATION
                        """,
                        Integer.class
                )
        );

        SQLException cause = assertInstanceOf(
                SQLException.class,
                exception.getCause()
        );

        assertEquals(942, cause.getErrorCode());
    }

    @Test
    void shouldNotHaveBroadDatabasePrivileges() {

        Integer result = jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*)
                FROM session_privs
                WHERE privilege LIKE '%ANY%'
                   OR privilege = 'UNLIMITED TABLESPACE'
                """,
                Integer.class
        );

        assertEquals(0, result);
    }

}