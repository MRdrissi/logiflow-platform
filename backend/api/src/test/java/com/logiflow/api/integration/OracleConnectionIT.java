package com.logiflow.api.integration;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.junit.jupiter.api.Assertions.assertEquals;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = "eureka.client.enabled=false"
)
class OracleConnectionIT {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void shouldConnectToOracle() {
        Integer result = jdbcTemplate.queryForObject(
                "SELECT 1 FROM dual",
                Integer.class
        );

        assertEquals(1, result);
    }

    @Test
    void shouldUseApplicationUser() {
        String username = jdbcTemplate.queryForObject(
                "SELECT USER FROM dual",
                String.class
        );

        assertEquals("LOGIFLOW_APP", username);
    }

    @Test
    void shouldUseCorrectPdb() {
        String pdb = jdbcTemplate.queryForObject(
                "SELECT SYS_CONTEXT('USERENV', 'CON_NAME') FROM dual",
                String.class
        );

        assertEquals("FREEPDB1", pdb);
    }
}