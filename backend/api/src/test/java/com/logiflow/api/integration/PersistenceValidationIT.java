package com.logiflow.api.integration;

import com.logiflow.api.persistence.PersistenceValidationRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = "eureka.client.enabled=false"
)
@Transactional
class PersistenceValidationIT {

    @Autowired
    private PersistenceValidationRepository repository;

    @Test
    void shouldInsertReadAndUpdateRecord() {

        // INSERT
        long id = repository.insert("CREATED");

        assertTrue(id > 0);

        // SELECT
        assertEquals(
                "CREATED",
                repository.findStatusById(id)
        );

        // UPDATE
        int affectedRows = repository.updateStatus(
                id,
                "UPDATED"
        );

        assertEquals(1, affectedRows);

        // Verify updated value
        assertEquals(
                "UPDATED",
                repository.findStatusById(id)
        );
    }
}