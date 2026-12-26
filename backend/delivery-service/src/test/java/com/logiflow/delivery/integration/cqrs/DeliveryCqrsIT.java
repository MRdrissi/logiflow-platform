package com.logiflow.delivery.integration.cqrs;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Run with an isolated Oracle test schema and no concurrent writers.
@SpringBootTest(properties = "eureka.client.enabled=false")
class DeliveryCqrsIT extends DeliveryCqrsContract {
    @MockitoSpyBean
    JdbcTemplate jdbcTemplate;

    @Test
    void abortsTheOracleTransactionOnProjectionFailure() throws Exception {
        String body = order(owner);
        UUID key = UUID.randomUUID();
        doThrow(new DataIntegrityViolationException("Projection failure")).doCallRealMethod()
                .when(jdbcTemplate).update(contains("INSERT INTO DELIVERY_READ_MODEL"), any(Object[].class));
        write(BASE, client, key, body).andExpect(status().isInternalServerError());
        assertEquals(0, count("DELIVERY_EVENTS", owner));
        assertEquals(0, count("DELIVERY_COMMAND_RECEIPTS", owner));
        write(BASE, client, key, body).andExpect(status().isCreated());
    }
}
