package com.logiflow.delivery.integration.cqrs;

import com.logiflow.delivery.domain.repository.DeliveryQuoteStore;
import com.logiflow.delivery.infrastructure.messaging.publisher.DeliveryEventPublisher;
import com.logiflow.delivery.infrastructure.persistence.projection.DeliveryProjectionRebuild;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.UUID;

import static com.logiflow.delivery.DeliveryFixtures.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

abstract class DeliveryCqrsContract {
    static final String BASE = "/api/deliveries";
    static final String CANCEL = """
            {"expectedVersion":1,"reason":"OTHER","comment":"Wrong recipient"}
            """;
    final String owner = UUID.randomUUID().toString();
    private final String other = UUID.randomUUID().toString();
    final RequestPostProcessor client = user(owner, "CLIENT");
    private final RequestPostProcessor stranger = user(other, "CLIENT");
    private final RequestPostProcessor admin = user("admin", "ADMIN");
    private final RequestPostProcessor driver = user("driver", "DRIVER");
    private final JsonMapper json = JsonMapper.builder().build();

    @Autowired WebApplicationContext context;
    @Autowired DeliveryQuoteStore quotes;
    @Autowired DeliveryProjectionRebuild replay;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean JwtDecoder decoder;
    // H2 has no queues, and a committed Oracle message would outlive its deleted delivery.
    @MockitoBean DeliveryEventPublisher publisher;
    private MockMvc mvc;

    @BeforeEach
    void prepare() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @AfterEach
    void cleanup() {
        jdbc.update("DELETE FROM DELIVERY_COMMAND_RECEIPTS WHERE ACTOR_ID IN (?, ?)", owner, other);
        jdbc.update("DELETE FROM DELIVERY_READ_MODEL WHERE CLIENT_ID IN (?, ?)", owner, other);
        jdbc.update("DELETE FROM DELIVERY_EVENTS WHERE ACTOR_ID IN (?, ?)", owner, other);
        jdbc.update("DELETE FROM DELIVERY_QUOTES WHERE CLIENT_ID IN (?, ?)", owner, other);
    }

    private static RequestPostProcessor user(String subject, String role) {
        return jwt().jwt(token -> token.subject(subject))
                .authorities(new SimpleGrantedAuthority("ROLE_" + role));
    }

    String order(String subject) {
        var command = withQuote(quotes, createCommand(UUID.randomUUID(), subject,
                PICKUP, DESTINATION, PARCEL));
        return "{\"quoteId\":\"" + command.quoteId() + "\"," + QUOTE_REQUEST.substring(1);
    }

    ResultActions write(String path, RequestPostProcessor actor, UUID key, String body)
            throws Exception {
        return mvc.perform(post(path).with(actor).contentType("application/json")
                .header("Idempotency-Key", key.toString()).content(body));
    }

    private JsonNode body(ResultActions response) throws Exception {
        return json.readTree(response.andReturn().getResponse().getContentAsByteArray());
    }

    private JsonNode createOrder() throws Exception {
        return body(write(BASE, client, UUID.randomUUID(), order(owner))
                .andExpect(status().isCreated()));
    }

    @Test
    void lifecycleAndRetriesPreserveTheOriginalResponse() throws Exception {
        UUID key = UUID.randomUUID();
        String request = order(owner);
        JsonNode created = body(write(BASE, client, key, request)
                .andExpect(status().isCreated()).andExpect(jsonPath("$.clientId").value(owner))
                .andExpect(jsonPath("$.quoteId").doesNotExist()));
        String path = BASE + "/" + created.get("id").asString();
        assertEquals(created, body(mvc.perform(get(path).with(client)).andExpect(status().isOk())));
        write(BASE, client, UUID.randomUUID(), request).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("QUOTE_INVALID"));
        write(BASE, client, key, order(owner)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_CONFLICT"));
        UUID cancelKey = UUID.randomUUID();
        JsonNode cancelled = body(write(path + "/cancel", client, cancelKey, CANCEL)
                .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(2))
                .andExpect(jsonPath("$.cancellation.comment").value("Wrong recipient")));
        assertEquals(created.get("price"), cancelled.get("price"));
        assertEquals(cancelled, body(write(path + "/cancel", client, cancelKey, CANCEL)
                .andExpect(status().isOk())));
        assertEquals(created, body(write(BASE, client, key, request)
                .andExpect(status().isCreated()).andExpect(header().string("Location", path))));
        write(path + "/cancel", client, UUID.randomUUID(), CANCEL)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("VERSION_CONFLICT"));
        write(path + "/cancel", client, UUID.randomUUID(), CANCEL.replace(":1", ":2"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INVALID_DELIVERY_STATE"));
        assertEquals(cancelled, body(mvc.perform(get(path).with(admin)).andExpect(status().isOk())));
        mvc.perform(get(path + "/history").with(client)).andExpect(status().isOk())
                .andExpect(jsonPath("$.events.length()").value(2))
                .andExpect(jsonPath("$.events[0].type").value("DeliveryCancelled"))
                .andExpect(jsonPath("$.events[1].type").value("DeliveryCreated"))
                .andExpect(jsonPath("$.events[0].length()").value(4))
                .andExpect(jsonPath("$.events[*].payload").doesNotExist());
    }

    @Test
    void accessBoundariesAndInvisibleResources() throws Exception {
        String path = BASE + "/" + createOrder().get("id").asString();
        for (String url : new String[]{path, path + "/history"}) {
            mvc.perform(get(url).with(stranger)).andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("DELIVERY_NOT_FOUND"));
            mvc.perform(get(url).with(driver)).andExpect(status().isForbidden());
            mvc.perform(get(url).with(admin)).andExpect(status().isOk());
        }
        mvc.perform(get(BASE)).andExpect(status().isUnauthorized());
        mvc.perform(get(BASE).with(driver)).andExpect(status().isForbidden());
        mvc.perform(get(BASE).with(stranger)).andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(get(BASE).param("clientId", owner).with(stranger)).andExpect(status().isBadRequest());
        for (var forbidden : new RequestPostProcessor[]{driver, admin}) {
            write(BASE, forbidden, UUID.randomUUID(), "{}").andExpect(status().isForbidden());
            write(path + "/cancel", forbidden, UUID.randomUUID(), CANCEL).andExpect(status().isForbidden());
        }
        write(path + "/cancel", stranger, UUID.randomUUID(), CANCEL.replace(":1", ":7"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("DELIVERY_NOT_FOUND"));
        write(BASE, stranger, UUID.randomUUID(), order(owner))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("QUOTE_INVALID"));
        assertEquals(0, count("DELIVERY_EVENTS", other));
    }

    int count(String table, String actor) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE ACTOR_ID = ?",
                Integer.class, actor);
    }

    @Test
    void filtersIntersectBeforeCountingAndPaging() throws Exception {
        var first = createOrder();
        var second = createOrder();
        write(BASE, stranger, UUID.randomUUID(), order(other)).andExpect(status().isCreated());
        String firstPath = BASE + "/" + first.get("id").asString();
        write(firstPath + "/cancel", client, UUID.randomUUID(), CANCEL).andExpect(status().isOk());
        mvc.perform(get(BASE).with(client).param("size", "1").param("search", "  rABat ")
                        .param("statuses", "CANCELLED", "REQUESTED")
                        .param("createdFrom", first.get("createdAt").asString())
                        .param("createdTo", second.get("createdAt").asString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.content[0].id").value(second.get("id").asString()));
        mvc.perform(get(BASE).with(admin).param("clientId", owner)
                        .param("sort", "createdAt,asc").param("size", "1"))
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content[0].id").value(first.get("id").asString()));
        mvc.perform(get(BASE).with(client).param("page", "3").param("size", "1"))
                .andExpect(jsonPath("$.content").isEmpty())
                .andExpect(jsonPath("$.totalElements").value(2));
        mvc.perform(get(BASE).with(client).param("tab", "ACTIVE").param("statuses", "CANCELLED"))
                .andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(get(BASE).with(client).param("tab", "HISTORY").param("search", "hassan"))
                .andExpect(jsonPath("$.totalElements").value(1));
        mvc.perform(get(BASE).with(client).param("search", first.get("reference").asString().toLowerCase()))
                .andExpect(jsonPath("$.totalElements").value(1));
        mvc.perform(get(BASE).with(client).param("search", "%"))
                .andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    void rejectsMalformedFiltersHeadersAndCommands() throws Exception {
        for (String query : new String[]{"size=101", "page=-1", "sort=status", "tab=BAD",
                "statuses=BAD", "createdFrom=2030-01-01T00:00:00Z&createdTo=2029-01-01T00:00:00Z"}) {
            mvc.perform(get(BASE + "?" + query).with(client)).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        }
        String request = order(owner);
        mvc.perform(post(BASE).with(client).contentType("application/json").content(request))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        write(BASE, client, UUID.randomUUID(), "{\"clientId\":\"spoof\"," + request.substring(1))
                .andExpect(status().isBadRequest());
        write(BASE, client, UUID.randomUUID(), request.replace("Documents", "Different"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("QUOTE_MISMATCH"));
        write(BASE + "/" + UUID.randomUUID() + "/cancel", client, UUID.randomUUID(),
                "{\"expectedVersion\":1,\"reason\":\"OTHER\"}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_CANCELLATION_REASON"));
        assertEquals(0, count("DELIVERY_EVENTS", owner));
        assertEquals(0, count("DELIVERY_COMMAND_RECEIPTS", owner));
    }

    @Test
    @Transactional
    void replaysBothAggregateVersionsWithoutTouchingEvents() throws Exception {
        String path = BASE + "/" + createOrder().get("id").asString();
        createOrder();
        write(path + "/cancel", client, UUID.randomUUID(), CANCEL).andExpect(status().isOk());
        var before = body(mvc.perform(get(BASE).with(client)).andExpect(status().isOk()));
        var history = body(mvc.perform(get(path + "/history").with(client)).andExpect(status().isOk()));
        var events = jdbc.queryForList("SELECT EVENT_ID FROM DELIVERY_EVENTS ORDER BY EVENT_ID", String.class);
        jdbc.update("DELETE FROM DELIVERY_READ_MODEL WHERE CLIENT_ID = ?", owner);
        replay.rebuild();
        replay.rebuild();
        assertEquals(before, body(mvc.perform(get(BASE).with(client)).andExpect(status().isOk())));
        assertEquals(history, body(mvc.perform(get(path + "/history").with(client)).andExpect(status().isOk())));
        assertEquals(events, jdbc.queryForList("SELECT EVENT_ID FROM DELIVERY_EVENTS ORDER BY EVENT_ID", String.class));
    }

    @Test
    @Transactional
    void incompatibleStoredSchemaIsReportedWithoutLosingTheProjection() throws Exception {
        var original = createOrder();
        jdbc.update("UPDATE DELIVERY_EVENTS SET EVENT_SCHEMA_VERSION = 1 WHERE ACTOR_ID = ?", owner);
        assertThrows(IllegalStateException.class, replay::rebuild);
        assertEquals(original, body(mvc.perform(get(BASE + "/" + original.get("id").asString())
                .with(client)).andExpect(status().isOk())));
    }
}
