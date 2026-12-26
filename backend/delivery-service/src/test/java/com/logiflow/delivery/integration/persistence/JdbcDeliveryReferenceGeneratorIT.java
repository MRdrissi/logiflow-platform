package com.logiflow.delivery.integration.persistence;

import com.logiflow.delivery.domain.repository.DeliveryReferenceGenerator;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = "eureka.client.enabled=false"
)
@Transactional
class JdbcDeliveryReferenceGeneratorIT {

    private static final Instant CREATED_AT =
            Instant.parse("2027-01-10T23:59:59Z");

    @Autowired
    private DeliveryReferenceGenerator generator;

    @Test
    void shouldFormatReferenceWithUtcCreationDate() {

        String reference = generator.nextReference(CREATED_AT);

        assertTrue(
                reference.matches("LF-20270110-\\d{4,}"),
                reference
        );
    }

    @Test
    void shouldGenerateUniqueReferences() {

        Set<String> references = new HashSet<>();

        for (int i = 0; i < 50; i++) {
            assertTrue(references.add(generator.nextReference(CREATED_AT)));
        }
    }
}
