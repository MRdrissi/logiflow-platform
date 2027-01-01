package com.logiflow.delivery.integration.cqrs;

import com.logiflow.delivery.domain.command.AssignDelivery;
import com.logiflow.delivery.domain.command.FailAttempt;
import com.logiflow.delivery.domain.command.ReassignDelivery;
import com.logiflow.delivery.domain.command.ResumeDelivery;
import com.logiflow.delivery.domain.command.StartPickup;
import com.logiflow.delivery.domain.event.metadata.EventMetadata;
import com.logiflow.delivery.domain.model.enums.DeliveryOperation;
import com.logiflow.delivery.domain.model.valueobjects.DeliveryAssignment;
import com.logiflow.delivery.domain.model.valueobjects.DriverContact;
import com.logiflow.delivery.domain.repository.DeliveryEventStore;
import com.logiflow.delivery.domain.repository.DeliveryQuoteStore;
import com.logiflow.delivery.domain.repository.DriverContactStore;
import com.logiflow.delivery.infrastructure.messaging.publisher.DeliveryEventPublisher;
import com.logiflow.delivery.infrastructure.persistence.event.DeliveryEventSerializer;
import com.logiflow.delivery.infrastructure.persistence.projection.DeliveryProjectionRebuild;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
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

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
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
    @Autowired DeliveryEventStore store;
    @Autowired DriverContactStore contacts;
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
        // Two orders of the same instant are sorted by their random ID.
        while (!Instant.now().isAfter(Instant.parse(first.get("createdAt").asString()))) {
            Thread.onSpinWait();
        }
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
        for (String query : new String[]{"size=101", "page=-1", "sort=status", "tab=BAD", "alerts=BAD",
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

    private DeliveryAssignment assign(UUID id) {
        var assignment = new DeliveryAssignment(UUID.randomUUID(), UUID.randomUUID());
        var delivery = store.load(id).orElseThrow();
        store.append(delivery.assign(new AssignDelivery(UUID.randomUUID(), id, 1, assignment),
                UUID.randomUUID(), Instant.now()));
        return assignment;
    }

    @Test
    @Transactional
    void scheduledDeliveryIsActiveVisibleToItsOwnerAndSafeToReplay() throws Exception {
        UUID createKey = UUID.randomUUID();
        String request = order(owner);
        var created = body(write(BASE, client, createKey, request).andExpect(status().isCreated()));
        assertFalse(created.has("assignment"));
        UUID id = UUID.fromString(created.get("id").asString());
        String path = BASE + "/" + id;
        var first = assign(id);

        var detail = body(mvc.perform(get(path).with(client)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SCHEDULED"))
                .andExpect(jsonPath("$.version").value(2))
                .andExpect(jsonPath("$.assignment.driverId").value(first.driverId().toString()))
                .andExpect(jsonPath("$.assignment.routeId").value(first.routeId().toString())));
        mvc.perform(get(BASE).with(client).param("tab", "ACTIVE").param("statuses", "SCHEDULED"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].assignment.driverId").value(first.driverId().toString()));
        mvc.perform(get(BASE).with(client).param("tab", "HISTORY"))
                .andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(get(path).with(stranger)).andExpect(status().isNotFound());
        mvc.perform(get(path + "/history").with(stranger)).andExpect(status().isNotFound());
        mvc.perform(get(path + "/history").with(driver)).andExpect(status().isForbidden());
        var history = body(mvc.perform(get(path + "/history").with(client))
                .andExpect(status().isOk()).andExpect(jsonPath("$.events.length()").value(2))
                .andExpect(jsonPath("$.events[0].type").value("DeliveryAssigned"))
                .andExpect(jsonPath("$.events[0].status").value("SCHEDULED"))
                .andExpect(jsonPath("$.events[0].length()").value(4)));
        assertEquals(created, body(write(BASE, client, createKey, request).andExpect(status().isCreated())));
        replay.rebuild();
        assertEquals(detail, body(mvc.perform(get(path).with(client)).andExpect(status().isOk())));
        assertEquals(history, body(mvc.perform(get(path + "/history").with(client)).andExpect(status().isOk())));

        write(path + "/cancel", client, UUID.randomUUID(), CANCEL)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("VERSION_CONFLICT"));
        assertEquals(2, store.loadEvents(id).size());
    }

    @Test
    @Transactional
    void reassignmentAndOwnerCancellationKeepAllFourStepsAcrossRebuilds() throws Exception {
        var created = createOrder();
        UUID id = UUID.fromString(created.get("id").asString());
        String path = BASE + "/" + id;
        var first = assign(id);
        var second = new DeliveryAssignment(UUID.randomUUID(), UUID.randomUUID());
        store.append(store.load(id).orElseThrow().reassign(
                new ReassignDelivery(UUID.randomUUID(), id, 2, second), UUID.randomUUID(), Instant.now()));
        assertEquals(first, store.loadAtVersion(id, 2).orElseThrow().assignment());
        assertEquals(second, store.load(id).orElseThrow().assignment());
        mvc.perform(get(path).with(client)).andExpect(status().isOk())
                .andExpect(jsonPath("$.assignment.driverId").value(second.driverId().toString()))
                .andExpect(jsonPath("$.assignment.routeId").value(second.routeId().toString()));

        UUID key = UUID.randomUUID();
        String cancel = CANCEL.replace(":1", ":3");
        var result = body(write(path + "/cancel", client, key, cancel).andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(4)).andExpect(jsonPath("$.status").value("CANCELLED")));
        assertFalse(result.has("assignment"));
        assertEquals(created.get("price"), result.get("price"));
        assertEquals(result, body(write(path + "/cancel", client, key, cancel).andExpect(status().isOk())));
        mvc.perform(get(BASE).with(client).param("tab", "ACTIVE")).andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(get(BASE).with(client).param("tab", "HISTORY")).andExpect(jsonPath("$.totalElements").value(1));
        var history = body(mvc.perform(get(path + "/history").with(client)).andExpect(status().isOk())
                .andExpect(jsonPath("$.events.length()").value(4))
                .andExpect(jsonPath("$.events[0].type").value("DeliveryCancelled"))
                .andExpect(jsonPath("$.events[1].type").value("DeliveryReassigned"))
                .andExpect(jsonPath("$.events[1].status").value("SCHEDULED"))
                .andExpect(jsonPath("$.events[2].type").value("DeliveryAssigned"))
                .andExpect(jsonPath("$.events[3].type").value("DeliveryCreated"))
                .andExpect(jsonPath("$.events[*].payload").doesNotExist()));
        var events = store.loadEvents(id);
        assertEquals(4, events.size());
        org.mockito.Mockito.clearInvocations(publisher);
        replay.rebuild();
        replay.rebuild();
        org.mockito.Mockito.verifyNoInteractions(publisher);
        assertEquals(events, store.loadEvents(id));
        assertEquals(result, body(mvc.perform(get(path).with(client)).andExpect(status().isOk())));
        assertEquals(history, body(mvc.perform(get(path + "/history").with(client)).andExpect(status().isOk())));
    }

    @Test
    @Transactional
    void appendToAStreamWithoutAProjectionRestoresAllSteps() throws Exception {
        UUID id = UUID.fromString(createOrder().get("id").asString());
        jdbc.update("DELETE FROM DELIVERY_READ_MODEL WHERE DELIVERY_ID = ?", id.toString());
        assign(id);
        mvc.perform(get(BASE + "/" + id + "/history").with(client)).andExpect(status().isOk())
                .andExpect(jsonPath("$.events.length()").value(2))
                .andExpect(jsonPath("$.events[0].type").value("DeliveryAssigned"))
                .andExpect(jsonPath("$.events[1].type").value("DeliveryCreated"));
    }

    @Test
    @Transactional
    void aStartedPickupIsActiveAndCannotBeCancelled() throws Exception {
        UUID id = UUID.fromString(createOrder().get("id").asString());
        String path = BASE + "/" + id;
        var assignment = assign(id);
        store.append(store.load(id).orElseThrow().startPickup(
                new StartPickup(UUID.randomUUID(), id, 2, assignment), UUID.randomUUID(), Instant.now()));

        mvc.perform(get(path).with(client)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PICKING_UP"))
                .andExpect(jsonPath("$.assignment.driverId").value(assignment.driverId().toString()));
        mvc.perform(get(BASE).with(client).param("tab", "ACTIVE")).andExpect(jsonPath("$.totalElements").value(1));
        write(path + "/cancel", client, UUID.randomUUID(), CANCEL.replace(":1", ":2"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("VERSION_CONFLICT"));
        write(path + "/cancel", client, UUID.randomUUID(), CANCEL.replace(":1", ":3"))
                .andExpect(status().isConflict());
        assertEquals(3, store.loadEvents(id).size());
        replay.rebuild();
        mvc.perform(get(path + "/history").with(client)).andExpect(status().isOk())
                .andExpect(jsonPath("$.events[0].type").value("DeliveryPickupStarted"))
                .andExpect(jsonPath("$.events[0].status").value("PICKING_UP"));
    }

    // The events are appended directly: the commands of the driver come with the next tickets.
    private void execute(UUID id, DeliveryAssignment assignment, String... types) {
        for (String type : types) {
            boolean system = List.of("DeliveryInterrupted", "DeliveryReturnRequired",
                    "DeliveryFailed").contains(type);
            var metadata = new EventMetadata(UUID.randomUUID(), id,
                    store.load(id).orElseThrow().version() + 1, EventMetadata.SCHEMA_VERSION, Instant.now(),
                    system ? "execution-service" : assignment.driverId().toString(), UUID.randomUUID());
            store.append(new DeliveryEventSerializer().deserialize(type, metadata,
                    json.writeValueAsString(assignment)));
        }
    }

    @Test
    @Transactional
    void anExecutedDeliveryMovesFromActiveToHistoryAndRebuildsIdentically() throws Exception {
        UUID id = UUID.fromString(createOrder().get("id").asString());
        String path = BASE + "/" + id;
        var assignment = assign(id);
        execute(id, assignment, "DeliveryPickupStarted", "DeliveryPickupReached", "DeliveryCollected");
        mvc.perform(get(path).with(client)).andExpect(jsonPath("$.status").value("IN_TRANSIT"))
                .andExpect(jsonPath("$.assignment.driverId").value(assignment.driverId().toString()));
        mvc.perform(get(BASE).with(client).param("tab", "ACTIVE")).andExpect(jsonPath("$.totalElements").value(1));

        execute(id, assignment, "DeliveryDropOffStarted", "DeliveryDropOffReached",
                "DeliveryRecipientVerified", "DeliveryCompleted");
        var detail = body(mvc.perform(get(path).with(client)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DELIVERED")).andExpect(jsonPath("$.version").value(9)));
        assertFalse(detail.has("assignment"));
        mvc.perform(get(BASE).with(client).param("tab", "ACTIVE")).andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(get(BASE).with(client).param("tab", "HISTORY")).andExpect(jsonPath("$.totalElements").value(1));
        var history = body(mvc.perform(get(path + "/history").with(client)).andExpect(status().isOk())
                .andExpect(jsonPath("$.events.length()").value(9))
                .andExpect(jsonPath("$.events[0].status").value("DELIVERED"))
                .andExpect(jsonPath("$.events[4].status").value("IN_TRANSIT"))
                .andExpect(jsonPath("$.events[5].status").value("PICKING_UP")));
        replay.rebuild();
        assertEquals(detail, body(mvc.perform(get(path).with(client))));
        assertEquals(history, body(mvc.perform(get(path + "/history").with(client))));
    }

    @Test
    @Transactional
    void aFailedPickupKeepsItsStepsInTheHistory() throws Exception {
        UUID id = UUID.fromString(createOrder().get("id").asString());
        var assignment = assign(id);
        execute(id, assignment, "DeliveryPickupStarted", "DeliveryPickupReached");
        absent(id, assignment, DeliveryOperation.PICKUP);
        assertEquals("ABSENCE", alert(id));
        execute(id, assignment, "DeliveryFailed");
        assertNull(alert(id));
        mvc.perform(get(BASE).with(client).param("tab", "HISTORY").param("statuses", "FAILED"))
                .andExpect(jsonPath("$.totalElements").value(1));
        mvc.perform(get(BASE + "/" + id + "/history").with(client)).andExpect(status().isOk())
                .andExpect(jsonPath("$.events[0].status").value("FAILED"))
                .andExpect(jsonPath("$.events[1].type").value("DeliveryAttemptFailed"))
                .andExpect(jsonPath("$.events[1].operation").value("PICKUP"))
                .andExpect(jsonPath("$.events[1].status").value("PICKING_UP"));
    }

    @Test
    @Transactional
    void aReturnedParcelClosesTheDeliveryAsFailed() throws Exception {
        UUID id = UUID.fromString(createOrder().get("id").asString());
        String path = BASE + "/" + id;
        arriveAtTheDropOff(id);
        var assignment = store.load(id).orElseThrow().assignment();
        mvc.perform(get(path + "/return").with(driver)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_DELIVERY_STATE"));
        execute(id, assignment, "DeliveryReturnRequired", "DeliveryReturnStarted");
        mvc.perform(post(path + "/drop-off/confirmation").with(driver)).andExpect(status().isConflict());

        contacts.save(new DriverContact(UUID.randomUUID(), 1, "Sara", "Amrani",
                "+212600000005", "Dacia", "Dokker", "another-driver"));
        mvc.perform(post(path + "/return/arrival").with(user("another-driver", "DRIVER")))
                .andExpect(status().isNotFound());
        String confirmation = path + "/return/confirmation";
        for (var forbidden : new RequestPostProcessor[]{client, admin}) {
            mvc.perform(get(path + "/return").with(forbidden)).andExpect(status().isForbidden());
            mvc.perform(post(confirmation).with(forbidden).contentType("application/json")
                    .content("{\"code\":\"777777\"}")).andExpect(status().isForbidden());
        }
        mvc.perform(post(path + "/return/arrival").with(driver)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_TRANSIT"))
                .andExpect(jsonPath("$.requiredAt").isNotEmpty())
                .andExpect(jsonPath("$.arrivedAt").isNotEmpty())
                .andExpect(jsonPath("$.returnedAt").isEmpty())
                .andExpect(jsonPath("$.contact.fullName").value(PICKUP.contact().fullName()))
                .andExpect(jsonPath("$.contact.phoneNumber").value(PICKUP.contact().phoneNumber()))
                .andExpect(jsonPath("$.code.length()").value(4));
        jdbc.update("UPDATE ONE_TIME_CODES SET CODE_HASH = ? WHERE DELIVERY_ID = ? AND PURPOSE = 'RETURN'",
                new BCryptPasswordEncoder().encode("777777"), id.toString());
        // The code of the recipient does not work here.
        mvc.perform(post(confirmation).with(driver).contentType("application/json")
                        .content("{\"code\":\"654321\"}")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CODE_INVALID"));
        var closed = body(mvc.perform(post(confirmation).with(driver).contentType("application/json")
                        .content("{\"code\":\"777777\"}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.returnedAt").isNotEmpty())
                .andExpect(jsonPath("$.contact").isEmpty())
                .andExpect(jsonPath("$.instructions").isEmpty())
                .andExpect(jsonPath("$.code").isEmpty()));
        assertEquals(closed, body(mvc.perform(get(path + "/return").with(driver))));

        replay.rebuild();
        mvc.perform(get(path).with(client)).andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.driver").doesNotExist());
        mvc.perform(get(path + "/history").with(client)).andExpect(status().isOk())
                .andExpect(jsonPath("$.events[0].type").value("DeliveryFailed"))
                .andExpect(jsonPath("$.events[1].type").value("DeliveryReturned"))
                .andExpect(jsonPath("$.events[1].status").value("IN_TRANSIT"));
    }

    private void absent(UUID id, DeliveryAssignment assignment, DeliveryOperation operation) {
        var delivery = store.load(id).orElseThrow();
        store.append(delivery.failAttempt(new FailAttempt(UUID.randomUUID(), id, delivery.version(),
                assignment, operation), UUID.randomUUID(), Instant.now()));
    }

    @Test
    @Transactional
    void theHistoryCountsTheAttemptsOfEachOperation() throws Exception {
        UUID id = UUID.fromString(createOrder().get("id").asString());
        var assignment = assign(id);
        for (int attempt = 1; attempt <= 2; attempt++) {
            execute(id, assignment, "DeliveryPickupStarted", "DeliveryPickupReached");
            if (attempt == 1) absent(id, assignment, DeliveryOperation.PICKUP);
        }
        execute(id, assignment, "DeliveryCollected");
        for (int attempt = 1; attempt <= 2; attempt++) {
            execute(id, assignment, "DeliveryDropOffStarted", "DeliveryDropOffReached");
            absent(id, assignment, DeliveryOperation.DROP_OFF);
        }
        replay.rebuild();
        mvc.perform(get(BASE + "/" + id).with(client)).andExpect(jsonPath("$.status").value("IN_TRANSIT"))
                .andExpect(jsonPath("$.assignment.driverId").value(assignment.driverId().toString()));
        mvc.perform(get(BASE + "/" + id + "/history").with(client)).andExpect(status().isOk())
                .andExpect(jsonPath("$.events[0].type").value("DeliveryAttemptFailed"))
                .andExpect(jsonPath("$.events[0].status").value("IN_TRANSIT"))
                .andExpect(jsonPath("$.events[0].attempt").value(2))
                .andExpect(jsonPath("$.events[0].operation").value("DROP_OFF"))
                .andExpect(jsonPath("$.events[1].attempt").doesNotExist())
                .andExpect(jsonPath("$.events[1].operation").doesNotExist())
                .andExpect(jsonPath("$.events[3].attempt").value(1))
                .andExpect(jsonPath("$.events[9].status").value("PICKING_UP"))
                .andExpect(jsonPath("$.events[9].attempt").value(1));
    }

    @Test
    @Transactional
    void anEngagedPickupTakenOverByAnotherDriverStaysEngaged() throws Exception {
        UUID id = UUID.fromString(createOrder().get("id").asString());
        execute(id, assign(id), "DeliveryPickupStarted", "DeliveryInterrupted");
        assertEquals("INTERRUPTED", alert(id));
        var replacement = new DeliveryAssignment(UUID.randomUUID(), UUID.randomUUID());
        store.append(store.load(id).orElseThrow().reassign(
                new ReassignDelivery(UUID.randomUUID(), id, 4, replacement), UUID.randomUUID(), Instant.now()));
        assertNull(alert(id));
        replay.rebuild();
        mvc.perform(get(BASE + "/" + id).with(client)).andExpect(jsonPath("$.status").value("PICKING_UP"))
                .andExpect(jsonPath("$.assignment.driverId").value(replacement.driverId().toString()));
        mvc.perform(get(BASE + "/" + id + "/history").with(client)).andExpect(status().isOk())
                .andExpect(jsonPath("$.events[0].type").value("DeliveryReassigned"))
                .andExpect(jsonPath("$.events[0].status").value("PICKING_UP"));
    }

    private String alert(UUID id) {
        return jdbc.queryForObject("SELECT CURRENT_ALERT FROM DELIVERY_READ_MODEL WHERE DELIVERY_ID = ?",
                String.class, id.toString());
    }

    private List<Map<String, Object>> projected(UUID id) {
        return jdbc.queryForList("""
                SELECT d.STATUS, d.AGGREGATE_VERSION, d.DRIVER_ID, d.CURRENT_ALERT,
                    t.AGGREGATE_VERSION AS STEP, t.EVENT_TYPE, t.OCCURRED_AT, t.DRIVER_ID AS STEP_DRIVER
                FROM DELIVERY_READ_MODEL d JOIN DELIVERY_TIMELINE t ON t.DELIVERY_ID = d.DELIVERY_ID
                WHERE d.DELIVERY_ID = ? ORDER BY t.AGGREGATE_VERSION
                """, id.toString());
    }

    // The live projection and a rebuild must agree at each moment, not only at the end.
    private void assertAlert(String expected, UUID id) {
        assertEquals(expected, alert(id));
        var live = projected(id);
        assertEquals(store.load(id).orElseThrow().version(), live.size());
        replay.rebuild();
        assertEquals(live.toString(), projected(id).toString());
    }

    private DeliveryAssignment resumeLate(UUID id, DeliveryAssignment previous) {
        var receiver = new DeliveryAssignment(UUID.randomUUID(), UUID.randomUUID());
        var interrupted = store.load(id).orElseThrow();
        store.append(interrupted.resume(new ResumeDelivery(UUID.randomUUID(), id, interrupted.version(), previous,
                receiver, interrupted.destination().timeWindow().endAt().plusSeconds(480)),
                UUID.randomUUID(), Instant.now()));
        return receiver;
    }

    @Test
    @Transactional
    void theProjectionFollowsTheAlertsAndKeepsTheDriverOfEachStep() throws Exception {
        UUID id = UUID.fromString(createOrder().get("id").asString());
        var omar = assign(id);
        execute(id, omar, "DeliveryPickupStarted", "DeliveryPickupReached");
        assertAlert(null, id);
        absent(id, omar, DeliveryOperation.PICKUP);
        assertAlert("ABSENCE", id);
        execute(id, omar, "DeliveryPickupStarted");
        assertAlert(null, id);
        execute(id, omar, "DeliveryPickupReached", "DeliveryCollected", "DeliveryInterrupted");
        assertAlert("INTERRUPTED", id);

        var sara = resumeLate(id, omar);
        assertAlert("DELAYED", id);
        // The departure ends an absence, not a delay.
        execute(id, sara, "DeliveryDropOffStarted", "DeliveryDropOffReached");
        assertAlert("DELAYED", id);
        absent(id, sara, DeliveryOperation.DROP_OFF);
        assertAlert("ABSENCE", id);
        execute(id, sara, "DeliveryDropOffStarted", "DeliveryDropOffReached", "DeliveryRecipientVerified",
                "DeliveryCompleted");
        assertAlert(null, id);

        // The delivery no longer has a driver, but its steps do.
        var steps = projected(id);
        assertNull(steps.get(0).get("DRIVER_ID"));
        assertNull(steps.get(0).get("STEP_DRIVER"));
        for (var step : steps.subList(1, steps.size())) {
            boolean before = ((Number) step.get("STEP")).intValue() < 10;
            assertEquals((before ? omar : sara).driverId().toString(), step.get("STEP_DRIVER"));
        }
    }

    @Test
    @Transactional
    void aDelaySurvivesAMissingProjectionAndAReturnLastsUntilTheEnd() throws Exception {
        UUID id = UUID.fromString(createOrder().get("id").asString());
        var omar = assign(id);
        execute(id, omar, "DeliveryPickupStarted", "DeliveryPickupReached", "DeliveryCollected",
                "DeliveryInterrupted");
        var sara = resumeLate(id, omar);
        jdbc.update("DELETE FROM DELIVERY_READ_MODEL WHERE DELIVERY_ID = ?", id.toString());
        execute(id, sara, "DeliveryDropOffStarted");
        assertAlert("DELAYED", id);

        execute(id, sara, "DeliveryDropOffReached", "DeliveryReturnRequired");
        assertAlert("RETURN", id);
        // Another transfer during the return is never late.
        execute(id, sara, "DeliveryInterrupted");
        assertAlert("INTERRUPTED", id);
        var karim = resumeLate(id, sara);
        assertAlert("RETURN", id);
        execute(id, karim, "DeliveryReturnStarted", "DeliveryReturnReached");
        assertAlert("RETURN", id);
        absent(id, karim, DeliveryOperation.RETURN);
        assertAlert("ABSENCE", id);
        execute(id, karim, "DeliveryReturnStarted", "DeliveryReturnReached", "DeliveryReturned");
        assertAlert("RETURN", id);
        execute(id, karim, "DeliveryFailed");
        assertAlert(null, id);
    }

    // SFD DRV-08: Omar breaks down, Sara delivers after one absence.
    @Test
    @Transactional
    void eachDriverReadsOnlyTheirOwnSteps() throws Exception {
        UUID id = UUID.fromString(createOrder().get("id").asString());
        String path = BASE + "/" + id + "/driver-history";
        var omar = assign(id);
        execute(id, omar, "DeliveryPickupStarted", "DeliveryPickupReached");
        absent(id, omar, DeliveryOperation.PICKUP);
        execute(id, omar, "DeliveryPickupStarted", "DeliveryPickupReached", "DeliveryCollected",
                "DeliveryInterrupted");
        var sara = resumeLate(id, omar);
        execute(id, sara, "DeliveryDropOffStarted", "DeliveryDropOffReached");
        absent(id, sara, DeliveryOperation.DROP_OFF);
        execute(id, sara, "DeliveryDropOffStarted", "DeliveryDropOffReached", "DeliveryRecipientVerified",
                "DeliveryCompleted");

        for (var account : Map.of("omar", omar.driverId(), "sara", sara.driverId(),
                "karim", UUID.randomUUID()).entrySet()) {
            contacts.save(new DriverContact(account.getValue(), 1, "First", "Last",
                    "+212600000004", "Renault", "Kangoo", account.getKey()));
        }

        // The delivery is closed, and its read row no longer names a driver.
        var first = body(mvc.perform(get(path).with(user("omar", "DRIVER"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.events.length()").value(8))
                .andExpect(jsonPath("$.events[0].type").value("DeliveryInterrupted"))
                .andExpect(jsonPath("$.events[0].status").value("IN_TRANSIT"))
                .andExpect(jsonPath("$.events[4].operation").value("PICKUP"))
                .andExpect(jsonPath("$.events[7].type").value("DeliveryAssigned")));
        var second = body(mvc.perform(get(path).with(user("sara", "DRIVER"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.events.length()").value(8))
                .andExpect(jsonPath("$.events[0].type").value("DeliveryCompleted"))
                .andExpect(jsonPath("$.events[4].operation").value("DROP_OFF"))
                .andExpect(jsonPath("$.events[4].attempt").value(1))
                .andExpect(jsonPath("$.events[7].type").value("DeliveryResumed"))
                .andExpect(jsonPath("$.events[7].status").value("IN_TRANSIT"))
                .andExpect(jsonPath("$.events[7].delayMinutes").value(8)));

        for (String account : List.of("karim", "without-profile")) {
            mvc.perform(get(path).with(user(account, "DRIVER"))).andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("DELIVERY_NOT_FOUND"));
        }
        for (var forbidden : new RequestPostProcessor[]{client, admin}) {
            mvc.perform(get(path).with(forbidden)).andExpect(status().isForbidden());
        }
        replay.rebuild();
        assertEquals(first, body(mvc.perform(get(path).with(user("omar", "DRIVER")))));
        assertEquals(second, body(mvc.perform(get(path).with(user("sara", "DRIVER")))));
    }

    private List<String> actions(String path, RequestPostProcessor actor) throws Exception {
        var node = body(mvc.perform(get(path).with(actor)).andExpect(status().isOk())).get("allowedActions");
        List<String> actions = new ArrayList<>();
        node.forEach(action -> actions.add(action.asString()));
        return actions;
    }

    @Test
    @Transactional
    void theAllowedActionsFollowTheDelivery() throws Exception {
        UUID id = UUID.fromString(createOrder().get("id").asString());
        String path = BASE + "/" + id;
        assertEquals(List.of("CANCEL"), actions(path, client));
        var assignment = assign(id);
        // Nobody to call until the contact is received.
        assertEquals(List.of("CANCEL"), actions(path, client));
        contacts.save(new DriverContact(assignment.driverId(), 1, "Youssef", "Alami",
                "+212600000004", "Renault", "Kangoo", "driver"));
        assertEquals(List.of("CANCEL", "CONTACT_DRIVER"), actions(path, client));
        assertEquals(List.of(), actions(path, admin));
        // The list of the client does not contain the contact.
        mvc.perform(get(BASE).with(client)).andExpect(jsonPath("$.content[0].allowedActions.length()").value(1))
                .andExpect(jsonPath("$.content[0].allowedActions[0]").value("CANCEL"));

        execute(id, assignment, "DeliveryPickupStarted");
        assertEquals(List.of("CONTACT_DRIVER"), actions(path, client));
        execute(id, assignment, "DeliveryPickupReached", "DeliveryCollected");
        assertEquals(List.of("CONTACT_DRIVER"), actions(path, client));
        execute(id, assignment, "DeliveryDropOffStarted", "DeliveryDropOffReached",
                "DeliveryRecipientVerified", "DeliveryCompleted");
        assertEquals(List.of(), actions(path, client));
    }

    // SFD ADM-03: Omar breaks down, Sara takes over and will be late.
    @Test
    @Transactional
    void anAdministratorFindsTheAlertAndTheDriverOfEachStep() throws Exception {
        UUID id = UUID.fromString(createOrder().get("id").asString());
        String path = BASE + "/" + id;
        createOrder();
        var omar = assign(id);
        contacts.save(new DriverContact(omar.driverId(), 1, "Omar", "Idrissi",
                "+212600000004", "Renault", "Kangoo", "omar"));
        execute(id, omar, "DeliveryPickupStarted", "DeliveryPickupReached", "DeliveryCollected",
                "DeliveryInterrupted");
        mvc.perform(get(BASE).with(admin).param("clientId", owner).param("alerts", "INTERRUPTED"))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].alert").value("INTERRUPTED"))
                .andExpect(jsonPath("$.content[0].delayMinutes").doesNotExist());
        var sara = resumeLate(id, omar);

        mvc.perform(get(BASE).with(admin).param("clientId", owner).param("alerts", "INTERRUPTED"))
                .andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(get(BASE).with(admin).param("clientId", owner).param("alerts", "ABSENCE", "DELAYED")
                        .param("driverId", omar.driverId().toString()).param("statuses", "IN_TRANSIT")
                        .param("size", "1"))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(id.toString()))
                .andExpect(jsonPath("$.content[0].delayMinutes").value(8))
                .andExpect(jsonPath("$.content[0].assignment.driverId").value(sara.driverId().toString()));
        mvc.perform(get(BASE).with(admin).param("clientId", owner))
                .andExpect(jsonPath("$.totalElements").value(2));
        mvc.perform(get(BASE).with(client).param("alerts", "DELAYED")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        mvc.perform(get(path + "/history").with(admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.events.length()").value(7))
                .andExpect(jsonPath("$.events[0].driver.id").value(sara.driverId().toString()))
                // The contact of Sara has not been received yet.
                .andExpect(jsonPath("$.events[0].driver.name").doesNotExist())
                .andExpect(jsonPath("$.events[1].type").value("DeliveryInterrupted"))
                .andExpect(jsonPath("$.events[1].driver.length()").value(2))
                .andExpect(jsonPath("$.events[1].driver.name").value("Omar Idrissi"))
                .andExpect(jsonPath("$.events[5].driver.id").value(omar.driverId().toString()))
                .andExpect(jsonPath("$.events[6].driver").doesNotExist());

        // The client sees the delay, but neither the drivers of the steps nor a raw payload.
        mvc.perform(get(path).with(client)).andExpect(jsonPath("$.alert").value("DELAYED"))
                .andExpect(jsonPath("$.delayMinutes").value(8));
        mvc.perform(get(BASE).with(client).param("tab", "ACTIVE").param("statuses", "IN_TRANSIT"))
                .andExpect(jsonPath("$.content[0].alert").value("DELAYED"));
        String visible = body(mvc.perform(get(path + "/history").with(client)).andExpect(status().isOk()))
                .toString();
        for (String hidden : List.of("driver", "Omar", "Idrissi", "routeId", "payload", "actorId",
                omar.driverId().toString(), sara.driverId().toString())) {
            assertFalse(visible.contains(hidden), hidden);
        }

        execute(id, sara, "DeliveryDropOffStarted", "DeliveryDropOffReached", "DeliveryRecipientVerified",
                "DeliveryCompleted");
        replay.rebuild();
        mvc.perform(get(path).with(client)).andExpect(jsonPath("$.alert").doesNotExist())
                .andExpect(jsonPath("$.delayMinutes").doesNotExist());
        // Closed, and still among the deliveries of both drivers.
        for (var assignment : List.of(omar, sara)) {
            mvc.perform(get(BASE).with(admin).param("driverId", assignment.driverId().toString())
                            .param("tab", "HISTORY")).andExpect(jsonPath("$.totalElements").value(1))
                    .andExpect(jsonPath("$.content[0].id").value(id.toString()));
        }
    }

    // The codes only exist in the SMS and as a hash. Contacts and addresses stay in the detail.
    @Test
    @Transactional
    void noReadGivesACodeAndNoHistoryGivesAnAddress() throws Exception {
        UUID id = UUID.fromString(createOrder().get("id").asString());
        String path = BASE + "/" + id;
        arriveAtTheDropOff(id);
        verify(id, driver, "654321").andExpect(status().isOk());
        mvc.perform(post(path + "/drop-off/confirmation").with(driver)).andExpect(status().isOk());
        replay.rebuild();

        List<String> histories = List.of(
                read(path + "/history", client), read(path + "/history", admin),
                read(path + "/driver-history", driver));
        List<String> reads = new ArrayList<>(histories);
        reads.addAll(List.of(read(path, client), read(path, admin), read(BASE, client),
                read(BASE + "?clientId=" + owner, admin)));
        // The stored events are the source of every rebuild.
        store.loadEvents(id).forEach(event -> reads.add(new DeliveryEventSerializer().serialize(event)));
        for (String read : reads) {
            for (String hidden : List.of("\"code\"", "codeHash", "123456", "654321")) {
                assertFalse(read.contains(hidden), hidden);
            }
        }
        for (String history : histories) {
            for (String hidden : List.of("street", "latitude", "phoneNumber", "+212",
                    PICKUP.address().street(), DESTINATION.contact().fullName())) {
                assertFalse(history.contains(hidden), hidden);
            }
        }
    }

    private String read(String path, RequestPostProcessor actor) throws Exception {
        return body(mvc.perform(get(path).with(actor)).andExpect(status().isOk())).toString();
    }

    // SFD DRV-07: expected at 10:38 for a window that ends at 10:30.
    @Test
    @Transactional
    void aResumedDeliveryShowsItsDelayToTheClient() throws Exception {
        for (int delay : new int[]{8, -5}) {
            UUID id = UUID.fromString(createOrder().get("id").asString());
            var assignment = assign(id);
            execute(id, assignment, "DeliveryPickupStarted", "DeliveryPickupReached", "DeliveryCollected",
                    "DeliveryInterrupted");
            var receiver = new DeliveryAssignment(UUID.randomUUID(), UUID.randomUUID());
            var interrupted = store.load(id).orElseThrow();
            Instant arrival = interrupted.destination().timeWindow().endAt().plusSeconds(delay * 60L);
            store.append(interrupted.resume(new ResumeDelivery(UUID.randomUUID(), id, 6, assignment,
                    receiver, arrival), UUID.randomUUID(), Instant.now()));
            replay.rebuild();

            mvc.perform(get(BASE + "/" + id).with(client)).andExpect(jsonPath("$.status").value("IN_TRANSIT"))
                    .andExpect(jsonPath("$.assignment.driverId").value(receiver.driverId().toString()));
            mvc.perform(get(BASE + "/" + id + "/history").with(client)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.events[0].type").value("DeliveryResumed"))
                    .andExpect(jsonPath("$.events[0].status").value("IN_TRANSIT"))
                    .andExpect(jsonPath("$.events[0].estimatedArrivalAt").value(arrival.toString()))
                    .andExpect(jsonPath("$.events[0].delayMinutes").value(Math.max(0, delay)))
                    .andExpect(jsonPath("$.events[1].delayMinutes").doesNotExist());
        }
    }

    // A second breakdown hides the first delay, then the latest arrival replaces it.
    @Test
    @Transactional
    void theDelayComesFromTheLatestResumption() throws Exception {
        UUID id = UUID.fromString(createOrder().get("id").asString());
        var omar = assign(id);
        execute(id, omar, "DeliveryPickupStarted", "DeliveryPickupReached", "DeliveryCollected",
                "DeliveryInterrupted");
        var sara = resumeLate(id, omar);
        execute(id, sara, "DeliveryInterrupted");
        mvc.perform(get(BASE + "/" + id).with(admin)).andExpect(jsonPath("$.alert").value("INTERRUPTED"))
                .andExpect(jsonPath("$.delayMinutes").doesNotExist());

        var interrupted = store.load(id).orElseThrow();
        store.append(interrupted.resume(new ResumeDelivery(UUID.randomUUID(), id, interrupted.version(), sara,
                new DeliveryAssignment(UUID.randomUUID(), UUID.randomUUID()),
                interrupted.destination().timeWindow().endAt().plusSeconds(1500)), UUID.randomUUID(), Instant.now()));
        mvc.perform(get(BASE + "/" + id).with(admin)).andExpect(jsonPath("$.alert").value("DELAYED"))
                .andExpect(jsonPath("$.delayMinutes").value(25));
    }

    // The parcel goes back to its sender: the window of the recipient no longer counts.
    @Test
    @Transactional
    void aResumedReturnIsNeverLate() throws Exception {
        UUID id = UUID.fromString(createOrder().get("id").asString());
        var assignment = assign(id);
        execute(id, assignment, "DeliveryPickupStarted", "DeliveryPickupReached", "DeliveryCollected",
                "DeliveryDropOffStarted", "DeliveryDropOffReached", "DeliveryReturnRequired", "DeliveryInterrupted");
        var interrupted = store.load(id).orElseThrow();
        Instant arrival = interrupted.destination().timeWindow().endAt().plusSeconds(3600);
        store.append(interrupted.resume(new ResumeDelivery(UUID.randomUUID(), id, interrupted.version(), assignment,
                new DeliveryAssignment(UUID.randomUUID(), UUID.randomUUID()), arrival), UUID.randomUUID(), Instant.now()));
        mvc.perform(get(BASE + "/" + id + "/history").with(client)).andExpect(status().isOk())
                .andExpect(jsonPath("$.events[0].type").value("DeliveryResumed"))
                .andExpect(jsonPath("$.events[0].estimatedArrivalAt").value(arrival.toString()))
                .andExpect(jsonPath("$.events[0].delayMinutes").value(0));
    }

    @Test
    @Transactional
    void onlyAnAdministratorFiltersByDriver() throws Exception {
        UUID id = UUID.fromString(createOrder().get("id").asString());
        createOrder();
        String driverId = assign(id).driverId().toString();
        // An assignment without a known contact is still counted and listed.
        mvc.perform(get(BASE).with(admin).param("driverId", driverId)).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(id.toString()))
                .andExpect(jsonPath("$.content[0].driver").doesNotExist());
        mvc.perform(get(BASE).with(admin).param("driverId", driverId).param("statuses", "REQUESTED"))
                .andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(get(BASE).with(admin).param("driverId", UUID.randomUUID().toString()))
                .andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(get(BASE).with(admin).param("driverId", "bad")).andExpect(status().isBadRequest());
        mvc.perform(get(BASE).with(client).param("driverId", driverId)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    @Transactional
    void theAssignedDriverIsShownInTheDetailUntilTheCancellation() throws Exception {
        UUID id = UUID.fromString(createOrder().get("id").asString());
        String path = BASE + "/" + id;
        UUID driverId = assign(id).driverId();
        mvc.perform(get(path).with(client)).andExpect(status().isOk())
                .andExpect(jsonPath("$.driver").doesNotExist());

        contacts.save(new DriverContact(driverId, 3, "Youssef", "Alami", "+212600000004", "Renault", "Kangoo", null));
        contacts.save(new DriverContact(driverId, 2, "Old", "Name", "+212600000009", "Dacia", "Dokker", null));
        mvc.perform(get(path).with(client)).andExpect(status().isOk())
                .andExpect(jsonPath("$.driver.length()").value(3))
                .andExpect(jsonPath("$.driver.name").value("Youssef A."))
                .andExpect(jsonPath("$.driver.phoneNumber").value("+212600000004"))
                .andExpect(jsonPath("$.driver.vehicle").value("Renault Kangoo"));
        mvc.perform(get(path).with(admin)).andExpect(jsonPath("$.driver.name").value("Youssef Alami"));
        mvc.perform(get(path).with(stranger)).andExpect(status().isNotFound());
        mvc.perform(get(BASE).with(client)).andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].driver").doesNotExist());
        mvc.perform(get(BASE).with(admin).param("clientId", owner)).andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].driver.name").value("Youssef Alami"));

        contacts.save(new DriverContact(driverId, 4, "Youssef", "Alami", "+212600000005", "Renault", "Kangoo", null));
        mvc.perform(get(path).with(client)).andExpect(jsonPath("$.driver.phoneNumber").value("+212600000005"));

        write(path + "/cancel", client, UUID.randomUUID(), CANCEL.replace(":1", ":2"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.driver").doesNotExist());
        mvc.perform(get(path).with(client)).andExpect(status().isOk())
                .andExpect(jsonPath("$.driver").doesNotExist());
    }

    private DeliveryAssignment startPickup(UUID id) {
        var assignment = assign(id);
        contacts.save(new DriverContact(assignment.driverId(), 1, "Youssef", "Alami",
                "+212600000004", "Renault", "Kangoo", "driver"));
        store.append(store.load(id).orElseThrow().startPickup(
                new StartPickup(UUID.randomUUID(), id, 2, assignment), UUID.randomUUID(), Instant.now()));
        return assignment;
    }

    @Test
    @Transactional
    void theDriverArrivesOnceAndChecksTheParcel() throws Exception {
        UUID id = UUID.fromString(createOrder().get("id").asString());
        String path = BASE + "/" + id + "/pickup";
        startPickup(id);

        mvc.perform(get(path).with(driver)).andExpect(status().isOk())
                .andExpect(jsonPath("$.arrivedAt").isEmpty()).andExpect(jsonPath("$.code").isEmpty());
        mvc.perform(post(path + "/code").with(driver)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_DELIVERY_STATE"));

        var arrived = body(mvc.perform(post(path + "/arrival").with(driver)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PICKING_UP"))
                .andExpect(jsonPath("$.arrivedAt").isNotEmpty())
                .andExpect(jsonPath("$.parcel.category").value(PARCEL.category()))
                .andExpect(jsonPath("$.parcel.description").value(PARCEL.description()))
                .andExpect(jsonPath("$.parcel.fragile").value(PARCEL.fragile()))
                .andExpect(jsonPath("$.parcel.weightKg").exists())
                .andExpect(jsonPath("$.parcel.lengthCm").exists())
                .andExpect(jsonPath("$.parcel.widthCm").exists())
                .andExpect(jsonPath("$.parcel.heightCm").exists())
                .andExpect(jsonPath("$.code.length()").value(4))
                .andExpect(jsonPath("$.code.attemptsLeft").value(3))
                .andExpect(jsonPath("$.code.resendsLeft").value(3)));

        assertEquals(arrived, body(mvc.perform(post(path + "/arrival").with(driver)).andExpect(status().isOk())));
        assertEquals(arrived, body(mvc.perform(get(path).with(driver)).andExpect(status().isOk())));
        assertEquals(4, store.loadEvents(id).size());

        mvc.perform(post(path + "/code").with(driver)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CODE_RESEND_TOO_SOON"));
        makeResendable(id);
        mvc.perform(post(path + "/code").with(driver)).andExpect(status().isOk())
                .andExpect(jsonPath("$.arrivedAt").value(arrived.get("arrivedAt").asString()))
                .andExpect(jsonPath("$.code.resendsLeft").value(2));
        jdbc.update("UPDATE ONE_TIME_CODES SET RESEND_COUNT = 3 WHERE DELIVERY_ID = ?", id.toString());
        makeResendable(id);
        mvc.perform(post(path + "/code").with(driver)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CODE_RESEND_LIMIT_REACHED"));

        mvc.perform(get(BASE + "/" + id + "/history").with(client)).andExpect(status().isOk())
                .andExpect(jsonPath("$.events[0].type").value("DeliveryPickupReached"))
                .andExpect(jsonPath("$.events[0].status").value("PICKING_UP"));
    }

    private void makeResendable(UUID id) {
        jdbc.update("UPDATE ONE_TIME_CODES SET SENT_AT = ? WHERE DELIVERY_ID = ?",
                Instant.now().minusSeconds(61).atOffset(ZoneOffset.UTC), id.toString());
    }

    @Test
    @Transactional
    void onlyTheAssignedDriverReachesThePickup() throws Exception {
        UUID id = UUID.fromString(createOrder().get("id").asString());
        String path = BASE + "/" + id + "/pickup";

        for (var forbidden : new RequestPostProcessor[]{client, admin}) {
            mvc.perform(get(path).with(forbidden)).andExpect(status().isForbidden());
            mvc.perform(post(path + "/arrival").with(forbidden)).andExpect(status().isForbidden());
            mvc.perform(post(path + "/code").with(forbidden)).andExpect(status().isForbidden());
        }
        // An unknown driver, then a delivery of another driver.
        mvc.perform(post(path + "/arrival").with(driver)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("DELIVERY_NOT_FOUND"));
        var assignment = startPickup(id);
        contacts.save(new DriverContact(UUID.randomUUID(), 1, "Sara", "Amrani",
                "+212600000005", "Dacia", "Dokker", "another-driver"));
        mvc.perform(post(path + "/arrival").with(user("another-driver", "DRIVER")))
                .andExpect(status().isNotFound());
        mvc.perform(post(BASE + "/" + UUID.randomUUID() + "/pickup/arrival").with(driver))
                .andExpect(status().isNotFound());
        assertEquals(3, store.loadEvents(id).size());

        execute(id, assignment, "DeliveryPickupReached", "DeliveryCollected");
        mvc.perform(post(path + "/arrival").with(driver)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_DELIVERY_STATE"));
    }

    @Test
    @Transactional
    void aScheduledPickupCannotBeReached() throws Exception {
        UUID id = UUID.fromString(createOrder().get("id").asString());
        var assignment = assign(id);
        contacts.save(new DriverContact(assignment.driverId(), 1, "Youssef", "Alami",
                "+212600000004", "Renault", "Kangoo", "driver"));
        // An event published by an older driver service keeps the known account.
        contacts.save(new DriverContact(assignment.driverId(), 2, "Youssef", "Alami",
                "+212600000004", "Renault", "Kangoo", null));
        // Before leaving, the driver reads the sender and the parcel.
        mvc.perform(get(BASE + "/" + id + "/pickup").with(driver)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SCHEDULED"))
                .andExpect(jsonPath("$.contact.fullName").value(PICKUP.contact().fullName()))
                .andExpect(jsonPath("$.contact.phoneNumber").value(PICKUP.contact().phoneNumber()))
                .andExpect(jsonPath("$.instructions").value(PICKUP.instructions()))
                .andExpect(jsonPath("$.parcel.category").value(PARCEL.category()))
                .andExpect(jsonPath("$.arrivedAt").isEmpty()).andExpect(jsonPath("$.code").isEmpty());
        mvc.perform(post(BASE + "/" + id + "/pickup/arrival").with(driver)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_DELIVERY_STATE"));
        confirm(id, "123456").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_DELIVERY_STATE"));
    }

    // The value exists only in the SMS, so the tests replace the stored hash.
    private void setCode(UUID id, String value) {
        jdbc.update("UPDATE ONE_TIME_CODES SET CODE_HASH = ? WHERE DELIVERY_ID = ?",
                new BCryptPasswordEncoder().encode(value), id.toString());
    }

    private ResultActions confirm(UUID id, RequestPostProcessor actor, String body) throws Exception {
        return mvc.perform(post(BASE + "/" + id + "/pickup/confirmation").with(actor)
                .contentType("application/json").content(body));
    }

    private ResultActions confirm(UUID id, String code) throws Exception {
        return confirm(id, driver, "{\"code\":\"" + code + "\"}");
    }

    @Test
    @Transactional
    void theRightCodeCollectsTheParcelOnce() throws Exception {
        UUID id = UUID.fromString(createOrder().get("id").asString());
        String path = BASE + "/" + id;
        startPickup(id);
        confirm(id, "123456").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_DELIVERY_STATE"));
        mvc.perform(post(path + "/pickup/arrival").with(driver)).andExpect(status().isOk())
                .andExpect(jsonPath("$.collectedAt").isEmpty());
        setCode(id, "123456");
        for (var forbidden : new RequestPostProcessor[]{client, admin}) {
            confirm(id, forbidden, "{\"code\":\"123456\"}").andExpect(status().isForbidden());
        }

        var collected = body(confirm(id, "123456").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_TRANSIT"))
                .andExpect(jsonPath("$.collectedAt").isNotEmpty())
                .andExpect(jsonPath("$.contact").isEmpty())
                .andExpect(jsonPath("$.instructions").isEmpty())
                .andExpect(jsonPath("$.code").isEmpty()));

        // A lost response: the same confirmation gives the same result.
        assertEquals(collected, body(confirm(id, "123456").andExpect(status().isOk())));
        assertEquals(collected, body(mvc.perform(get(path + "/pickup").with(driver)).andExpect(status().isOk())));
        confirm(id, "654321").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CODE_ALREADY_USED"));
        mvc.perform(post(path + "/pickup/code").with(driver)).andExpect(status().isConflict());
        assertEquals(5, store.loadEvents(id).size());

        mvc.perform(get(path).with(client)).andExpect(jsonPath("$.status").value("IN_TRANSIT"));
        mvc.perform(get(path + "/history").with(client))
                .andExpect(jsonPath("$.events[0].type").value("DeliveryCollected"));
        write(path + "/cancel", client, UUID.randomUUID(), CANCEL.replace(":1", ":5"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INVALID_DELIVERY_STATE"));
    }

    @Test
    @Transactional
    void aRefusedCodeCollectsNothing() throws Exception {
        UUID id = UUID.fromString(createOrder().get("id").asString());
        String path = BASE + "/" + id + "/pickup";
        startPickup(id);
        mvc.perform(post(path + "/arrival").with(driver)).andExpect(status().isOk());
        setCode(id, "123456");

        for (String malformed : new String[]{"{}", "{\"code\":\"12345\"}", "{\"code\":\"12a456\"}", "[]"}) {
            confirm(id, driver, malformed).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        }
        confirm(id, "000000").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CODE_INVALID"));
        mvc.perform(get(path).with(driver)).andExpect(jsonPath("$.code.attemptsLeft").value(2));

        jdbc.update("UPDATE ONE_TIME_CODES SET SENT_AT = ? WHERE DELIVERY_ID = ?",
                Instant.now().minusSeconds(601).atOffset(ZoneOffset.UTC), id.toString());
        confirm(id, "123456").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CODE_EXPIRED"));
        makeResendable(id);

        confirm(id, "000000").andExpect(jsonPath("$.code").value("CODE_INVALID"));
        confirm(id, "000000").andExpect(jsonPath("$.code").value("CODE_BLOCKED"));
        confirm(id, "123456").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CODE_BLOCKED"));
        assertEquals(4, store.loadEvents(id).size());

        // Another code gives three new attempts.
        mvc.perform(post(path + "/code").with(driver)).andExpect(status().isOk())
                .andExpect(jsonPath("$.code.attemptsLeft").value(3));
        confirm(id, "123456").andExpect(jsonPath("$.code").value("CODE_INVALID"));
        setCode(id, "222333");
        confirm(id, "222333").andExpect(status().isOk());
    }

    @Test
    @Transactional
    void theRecipientReceivesAnotherCodeAtTheDropOff() throws Exception {
        UUID id = UUID.fromString(createOrder().get("id").asString());
        String path = BASE + "/" + id + "/drop-off";
        var assignment = startPickup(id);
        mvc.perform(get(path).with(driver)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_DELIVERY_STATE"));
        mvc.perform(post(BASE + "/" + id + "/pickup/arrival").with(driver)).andExpect(status().isOk());
        setCode(id, "123456");
        confirm(id, "123456").andExpect(status().isOk());

        mvc.perform(get(path).with(driver)).andExpect(status().isOk())
                .andExpect(jsonPath("$.startedAt").isEmpty()).andExpect(jsonPath("$.arrivedAt").isEmpty())
                .andExpect(jsonPath("$.contact.fullName").value(DESTINATION.contact().fullName()))
                .andExpect(jsonPath("$.contact.phoneNumber").value(DESTINATION.contact().phoneNumber()))
                .andExpect(jsonPath("$.instructions").value(DESTINATION.instructions()))
                .andExpect(jsonPath("$.code").isEmpty());
        for (String action : new String[]{"/arrival", "/code"}) {
            mvc.perform(post(path + action).with(driver)).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("INVALID_DELIVERY_STATE"));
        }
        execute(id, assignment, "DeliveryDropOffStarted");

        contacts.save(new DriverContact(UUID.randomUUID(), 1, "Sara", "Amrani",
                "+212600000005", "Dacia", "Dokker", "another-driver"));
        mvc.perform(post(path + "/arrival").with(user("another-driver", "DRIVER")))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("DELIVERY_NOT_FOUND"));
        for (var forbidden : new RequestPostProcessor[]{client, admin}) {
            mvc.perform(get(path).with(forbidden)).andExpect(status().isForbidden());
            mvc.perform(post(path + "/arrival").with(forbidden)).andExpect(status().isForbidden());
            mvc.perform(post(path + "/code").with(forbidden)).andExpect(status().isForbidden());
        }

        var arrived = body(mvc.perform(post(path + "/arrival").with(driver)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_TRANSIT"))
                .andExpect(jsonPath("$.startedAt").isNotEmpty())
                .andExpect(jsonPath("$.arrivedAt").isNotEmpty())
                .andExpect(jsonPath("$.parcel.category").value(PARCEL.category()))
                .andExpect(jsonPath("$.code.length()").value(4))
                .andExpect(jsonPath("$.code.attemptsLeft").value(3)));
        assertEquals(arrived, body(mvc.perform(post(path + "/arrival").with(driver)).andExpect(status().isOk())));
        assertEquals(arrived, body(mvc.perform(get(path).with(driver)).andExpect(status().isOk())));
        assertEquals(7, store.loadEvents(id).size());
        assertEquals(2, jdbc.queryForObject("SELECT COUNT(DISTINCT CODE_HASH) FROM ONE_TIME_CODES "
                + "WHERE DELIVERY_ID = ?", Integer.class, id.toString()));

        mvc.perform(post(path + "/code").with(driver)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CODE_RESEND_TOO_SOON"));
        makeResendable(id);
        mvc.perform(post(path + "/code").with(driver)).andExpect(status().isOk())
                .andExpect(jsonPath("$.code.resendsLeft").value(2));

        mvc.perform(get(BASE + "/" + id + "/history").with(client)).andExpect(status().isOk())
                .andExpect(jsonPath("$.events[0].type").value("DeliveryDropOffReached"))
                .andExpect(jsonPath("$.events[1].type").value("DeliveryDropOffStarted"))
                .andExpect(jsonPath("$.events[0].status").value("IN_TRANSIT"));
    }

    private ResultActions verify(UUID id, RequestPostProcessor actor, String code) throws Exception {
        return mvc.perform(post(BASE + "/" + id + "/drop-off/verification").with(actor)
                .contentType("application/json").content("{\"code\":\"" + code + "\"}"));
    }

    // The driver is at the drop-off and the code of the recipient is 654321.
    private void arriveAtTheDropOff(UUID id) throws Exception {
        var assignment = startPickup(id);
        mvc.perform(post(BASE + "/" + id + "/pickup/arrival").with(driver)).andExpect(status().isOk());
        setCode(id, "123456");
        confirm(id, "123456").andExpect(status().isOk());
        execute(id, assignment, "DeliveryDropOffStarted");
        verify(id, driver, "654321").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_DELIVERY_STATE"));
        mvc.perform(post(BASE + "/" + id + "/drop-off/arrival").with(driver)).andExpect(status().isOk())
                .andExpect(jsonPath("$.verifiedAt").isEmpty());
        jdbc.update("UPDATE ONE_TIME_CODES SET CODE_HASH = ? WHERE DELIVERY_ID = ? AND PURPOSE = 'DROP_OFF'",
                new BCryptPasswordEncoder().encode("654321"), id.toString());
    }

    @Test
    @Transactional
    void theCodeOfTheRecipientIsVerifiedOnceBeforeTheHandover() throws Exception {
        UUID id = UUID.fromString(createOrder().get("id").asString());
        String path = BASE + "/" + id;
        arriveAtTheDropOff(id);

        for (var forbidden : new RequestPostProcessor[]{client, admin}) {
            verify(id, forbidden, "654321").andExpect(status().isForbidden());
        }
        contacts.save(new DriverContact(UUID.randomUUID(), 1, "Sara", "Amrani",
                "+212600000005", "Dacia", "Dokker", "another-driver"));
        verify(id, user("another-driver", "DRIVER"), "654321").andExpect(status().isNotFound());
        // Not counted as an error.
        verify(id, driver, "65432").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        // The code of the sender does not work here.
        verify(id, driver, "123456").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CODE_INVALID"));
        mvc.perform(get(path + "/drop-off").with(driver))
                .andExpect(jsonPath("$.code.attemptsLeft").value(2));

        var verified = body(verify(id, driver, "654321").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_TRANSIT"))
                .andExpect(jsonPath("$.verifiedAt").isNotEmpty())
                .andExpect(jsonPath("$.code").isEmpty()));

        // A lost response, then each action of the previous step.
        assertEquals(verified, body(verify(id, driver, "654321").andExpect(status().isOk())));
        assertEquals(verified, body(mvc.perform(get(path + "/drop-off").with(driver))));
        assertEquals(verified, body(mvc.perform(post(path + "/drop-off/arrival").with(driver))
                .andExpect(status().isOk())));
        verify(id, driver, "111111").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CODE_ALREADY_USED"));
        makeResendable(id);
        mvc.perform(post(path + "/drop-off/code").with(driver)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_DELIVERY_STATE"));
        assertEquals(8, store.loadEvents(id).size());

        // The client sees the verification, and no handover yet.
        mvc.perform(get(path).with(client)).andExpect(jsonPath("$.status").value("IN_TRANSIT"));
        mvc.perform(get(path + "/history").with(client)).andExpect(status().isOk())
                .andExpect(jsonPath("$.events[0].type").value("DeliveryRecipientVerified"))
                .andExpect(jsonPath("$.events[0].status").value("IN_TRANSIT"))
                .andExpect(jsonPath("$.events[0].occurredAt")
                        .value(verified.get("verifiedAt").asString()));
    }

    @Test
    @Transactional
    void theHandoverClosesTheDeliveryOnce() throws Exception {
        UUID id = UUID.fromString(createOrder().get("id").asString());
        String path = BASE + "/" + id;
        String confirmation = path + "/drop-off/confirmation";
        arriveAtTheDropOff(id);

        // No handover before the verification.
        mvc.perform(post(confirmation).with(driver)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_DELIVERY_STATE"));
        verify(id, driver, "654321").andExpect(status().isOk())
                .andExpect(jsonPath("$.deliveredAt").isEmpty());
        for (var forbidden : new RequestPostProcessor[]{client, admin}) {
            mvc.perform(post(confirmation).with(forbidden)).andExpect(status().isForbidden());
        }
        contacts.save(new DriverContact(UUID.randomUUID(), 1, "Sara", "Amrani",
                "+212600000005", "Dacia", "Dokker", "another-driver"));
        var another = user("another-driver", "DRIVER");
        mvc.perform(post(confirmation).with(another)).andExpect(status().isNotFound());
        mvc.perform(get(path).with(client)).andExpect(jsonPath("$.driver.name").value("Youssef A."));

        var delivered = body(mvc.perform(post(confirmation).with(driver)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DELIVERED"))
                .andExpect(jsonPath("$.deliveredAt").isNotEmpty())
                .andExpect(jsonPath("$.contact").isEmpty())
                .andExpect(jsonPath("$.instructions").isEmpty())
                .andExpect(jsonPath("$.code").isEmpty()));

        // A lost response, then each action that came before.
        assertEquals(delivered, body(mvc.perform(post(confirmation).with(driver)).andExpect(status().isOk())));
        assertEquals(delivered, body(mvc.perform(get(path + "/drop-off").with(driver))));
        assertEquals(delivered, body(mvc.perform(post(path + "/drop-off/arrival").with(driver))));
        assertEquals(delivered, body(verify(id, driver, "654321")));
        mvc.perform(post(path + "/drop-off/code").with(driver)).andExpect(status().isConflict());
        mvc.perform(get(path + "/pickup").with(driver)).andExpect(status().isNotFound());
        mvc.perform(post(path + "/pickup/arrival").with(driver)).andExpect(status().isNotFound());
        mvc.perform(post(confirmation).with(another)).andExpect(status().isNotFound());
        assertEquals(9, store.loadEvents(id).size());

        // The client reads the real time and can no longer contact the driver or cancel.
        mvc.perform(get(path).with(client)).andExpect(jsonPath("$.status").value("DELIVERED"))
                .andExpect(jsonPath("$.driver").doesNotExist())
                .andExpect(jsonPath("$.assignment").doesNotExist());
        mvc.perform(get(path + "/history").with(client))
                .andExpect(jsonPath("$.events[0].type").value("DeliveryCompleted"))
                .andExpect(jsonPath("$.events[0].occurredAt").value(delivered.get("deliveredAt").asString()));
        write(path + "/cancel", client, UUID.randomUUID(), CANCEL.replace(":1", ":9"))
                .andExpect(status().isConflict());
    }

    @Test
    @Transactional
    void anExpiredOrBlockedCodeOfTheRecipientIsReplaced() throws Exception {
        UUID id = UUID.fromString(createOrder().get("id").asString());
        String path = BASE + "/" + id + "/drop-off/code";
        arriveAtTheDropOff(id);

        for (String expected : new String[]{"CODE_INVALID", "CODE_INVALID", "CODE_BLOCKED"}) {
            verify(id, driver, "000000").andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value(expected));
        }
        verify(id, driver, "654321").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CODE_BLOCKED"));
        makeResendable(id);
        mvc.perform(post(path).with(driver)).andExpect(status().isOk())
                .andExpect(jsonPath("$.code.attemptsLeft").value(3));
        // The replaced code is lost.
        verify(id, driver, "654321").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CODE_INVALID"));

        setCode(id, "654321");
        jdbc.update("UPDATE ONE_TIME_CODES SET SENT_AT = ? WHERE DELIVERY_ID = ?",
                Instant.now().minusSeconds(601).atOffset(ZoneOffset.UTC), id.toString());
        verify(id, driver, "654321").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CODE_EXPIRED"));
        assertEquals(7, store.loadEvents(id).size());
    }
}
