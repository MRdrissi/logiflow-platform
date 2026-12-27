package com.logiflow.driver.integration.messaging;

import com.logiflow.driver.application.command.CreateDriverHandler;
import com.logiflow.driver.application.command.UpdateDriverHandler;
import com.logiflow.driver.application.command.invitation.SendInvitationHandler;
import com.logiflow.driver.application.command.shift.DriverActivityHandler;
import com.logiflow.driver.application.command.shift.ShiftHandler;
import com.logiflow.driver.domain.command.CreateDriver;
import com.logiflow.driver.domain.command.UpdateDriver;
import com.logiflow.driver.domain.exception.account.EmailAlreadyUsedException;
import com.logiflow.driver.domain.exception.account.IdentityServiceUnavailableException;
import com.logiflow.driver.domain.exception.update.DriverVersionConflictException;
import com.logiflow.driver.domain.model.Driver;
import com.logiflow.driver.domain.model.Vehicle;
import com.logiflow.driver.domain.model.enums.AccountStatus;
import com.logiflow.driver.domain.model.enums.Availability;
import com.logiflow.driver.domain.model.enums.VehicleType;
import com.logiflow.driver.domain.repository.DriverStore;
import com.logiflow.driver.domain.service.DriverAccounts;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionOperations;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

// Reads the queue as LOGIFLOW_DELIVERY: the Driver Service cannot read its own queue.
// Keycloak is replaced: no account and no email are created.
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = "eureka.client.enabled=false"
)
class DriverPublicationIT {

    private static final int NO_MESSAGE = 25228;
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    private CreateDriverHandler create;

    @Autowired
    private UpdateDriverHandler update;

    @Autowired
    private SendInvitationHandler invite;

    @Autowired
    private ShiftHandler shifts;

    @Autowired
    private DriverActivityHandler activity;

    @Autowired
    private TransactionOperations transactions;

    @Autowired
    private DriverStore drivers;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private DriverAccounts accounts;

    @Value("${spring.datasource.url}")
    private String jdbcUrl;

    @Value("${ORACLE_DELIVERY_PASSWORD}")
    private String deliveryPassword;

    private final String unique = UUID.randomUUID().toString().substring(0, 18);

    private Connection delivery;

    private record QueuedMessage(byte[] queueMessageId, JsonNode content) {
    }

    @BeforeEach
    void connect() throws SQLException {
        when(accounts.ensureAccount(any())).thenReturn(UUID.randomUUID().toString());
        delivery = DriverManager.getConnection(jdbcUrl, "LOGIFLOW_DELIVERY", deliveryPassword);
        delivery.setAutoCommit(false);
    }

    // Only the messages of this test are removed: the plate identifies them.
    @AfterEach
    void cleanup() throws SQLException {
        try (Connection connection = delivery) {
            for (QueuedMessage message : browse()) {
                remove(message.queueMessageId());
            }
            connection.commit();
        } finally {
            jdbcTemplate.update("DELETE FROM DRIVERS WHERE REGISTRATION_NUMBER = ?", plate());
        }
    }

    @Test
    void shouldPublishOneMessagePerSavedChange() throws SQLException {

        Driver created = create.handle(newDriver());
        Driver updated = update.handle(change(created, "+212600000004", email()));

        List<JsonNode> messages = messages();

        assertEquals(List.of("DriverCreated", "DriverUpdated"),
                messages.stream().map(message -> message.get("type").asString()).toList());
        assertEquals(List.of(1, 2), messages.stream()
                .map(message -> message.at("/aggregate/version").asInt()).toList());

        JsonNode last = messages.get(1);
        assertEquals(updated.id().toString(), last.at("/aggregate/id").asString());
        assertEquals("+212600000004", last.at("/payload/phoneNumber").asString());
        assertEquals("SALE", last.at("/payload/depot/code").asString());
        assertEquals(500, last.at("/payload/vehicle/maxWeightKg").asInt());
        assertEquals("OFFLINE", last.at("/payload/availability").asString());
        assertFalse(last.toString().contains(email()), "The email must not be published");
    }

    @Test
    void shouldChangeNothingWhenKeycloakRefuses() throws SQLException {

        Driver created = create.handle(newDriver());
        doThrow(new IdentityServiceUnavailableException("HTTP 500"))
                .when(accounts).updateAccount(any(), any());

        assertThrows(IdentityServiceUnavailableException.class, () -> update.handle(
                change(created, "+212600000004", "new." + email())));

        assertEquals(created, drivers.find(created.id()).orElseThrow());
        assertEquals(1, messages().size());
    }

    // The first update still holds the driver when the second one starts:
    // without the lock, both would read version 1 and succeed.
    @Test
    void shouldAcceptOnlyOneOfTwoSimultaneousUpdates() throws Exception {

        Driver created = create.handle(newDriver());
        CountDownLatch firstIsSaving = new CountDownLatch(1);

        doAnswer(call -> {
            firstIsSaving.countDown();
            Thread.sleep(1000);
            return null;
        }).when(accounts).updateAccount(any(), any());

        ExecutorService executor = Executors.newSingleThreadExecutor();

        try {
            Future<Driver> first = executor.submit(() -> update.handle(
                    change(created, "+212600000004", "new." + email())));
            assertTrue(firstIsSaving.await(30, TimeUnit.SECONDS));

            assertThrows(DriverVersionConflictException.class, () -> update.handle(
                    change(created, "+212600000005", email())));

            assertEquals(2, first.get(30, TimeUnit.SECONDS).version());
        } finally {
            executor.shutdownNow();
        }

        assertEquals("+212600000004", drivers.find(created.id())
                .orElseThrow().identity().phoneNumber());
        assertEquals(2, messages().size());
    }

    @Test
    void shouldPublishTheCreationOnceTheAccountExists() throws SQLException {

        doThrow(new IdentityServiceUnavailableException("HTTP 500"))
                .when(accounts).ensureAccount(any());

        Driver pending = create.handle(newDriver());

        assertEquals(AccountStatus.PENDING, pending.accountStatus());
        assertEquals(0, messages().size());

        doReturn(UUID.randomUUID().toString()).when(accounts).ensureAccount(any());
        invite.handle(pending.id());
        invite.handle(pending.id());

        assertEquals(1, messages().size());
    }

    @Test
    void shouldPublishNothingForARefusedCreation() throws SQLException {

        doThrow(new EmailAlreadyUsedException()).when(accounts).ensureAccount(any());

        assertThrows(EmailAlreadyUsedException.class, () -> create.handle(newDriver()));

        assertEquals(0, messages().size());
    }

    @Test
    void shouldPublishOneMessagePerAvailabilityChange() throws SQLException {

        Driver created = create.handle(newDriver());
        String accountId = drivers.findAccountId(created.id()).orElseThrow();

        Driver started = shifts.start(accountId);
        shifts.start(accountId);
        activity.routeStarted(created.id());
        activity.routeEnded(created.id());
        shifts.end(accountId);

        List<JsonNode> messages = messages();

        assertEquals(List.of(1, 2, 3, 4, 5), messages.stream()
                .map(message -> message.at("/aggregate/version").asInt()).toList());

        List<JsonNode> changes = messages.subList(1, 5);

        assertTrue(changes.stream().allMatch(message ->
                "DriverAvailabilityChanged".equals(message.get("type").asString())));
        assertEquals(List.of("AVAILABLE", "BUSY", "AVAILABLE", "OFFLINE"), changes.stream()
                .map(message -> message.at("/payload/availability").asString()).toList());

        assertEquals(started.shiftStartedAt(), Instant.parse(
                changes.get(1).at("/payload/shiftStartedAt").asString()));
        assertTrue(changes.get(3).at("/payload/shiftStartedAt").isNull());

        // The latest message is enough to know the whole driver.
        assertEquals("+212600000003", changes.get(3).at("/payload/phoneNumber").asString());
        assertEquals(plate(), changes.get(3)
                .at("/payload/vehicle/registrationNumber").asString());
    }

    @Test
    void shouldPublishNothingForARolledBackAvailability() throws SQLException {

        Driver created = create.handle(newDriver());
        shifts.start(drivers.findAccountId(created.id()).orElseThrow());

        transactions.executeWithoutResult(status -> {
            activity.routeStarted(created.id());
            status.setRollbackOnly();
        });

        assertEquals(Availability.AVAILABLE,
                drivers.find(created.id()).orElseThrow().availability());
        assertEquals(2, messages().size());
    }

    private String email() {
        return unique + "@example.com";
    }

    private String plate() {
        return unique.toUpperCase();
    }

    private CreateDriver newDriver() {
        return new CreateDriver(
                new Driver.Identity("Youssef", "Test", email(), "+212600000003"),
                "RABAT", vehicle());
    }

    private Vehicle vehicle() {
        return new Vehicle(VehicleType.CAR, "Renault", "Kangoo", plate());
    }

    private UpdateDriver change(Driver driver, String phoneNumber, String email) {
        return new UpdateDriver(driver.id(), driver.version(),
                new Driver.Identity("Youssef", "Test", email, phoneNumber),
                "SALE", vehicle());
    }

    private List<JsonNode> messages() throws SQLException {
        return browse().stream()
                .map(QueuedMessage::content)
                .sorted(Comparator.comparingInt(
                        message -> message.at("/aggregate/version").asInt()))
                .toList();
    }

    private List<QueuedMessage> browse() throws SQLException {

        List<QueuedMessage> messages = new ArrayList<>();
        boolean first = true;

        try (CallableStatement statement = delivery.prepareCall("""
                DECLARE
                    options DBMS_AQ.DEQUEUE_OPTIONS_T;
                    properties DBMS_AQ.MESSAGE_PROPERTIES_T;
                    queue_message_id RAW(16);
                    content JSON;
                    text CLOB;
                BEGIN
                    options.consumer_name := 'DELIVERY_SERVICE';
                    options.dequeue_mode := DBMS_AQ.BROWSE;
                    options.wait := DBMS_AQ.NO_WAIT;
                    options.navigation := CASE ? WHEN 1 THEN DBMS_AQ.FIRST_MESSAGE
                                                 ELSE DBMS_AQ.NEXT_MESSAGE END;
                    DBMS_AQ.DEQUEUE(
                        queue_name => 'LOGIFLOW_MESSAGING.DRIVER_EVENTS_Q',
                        dequeue_options => options,
                        message_properties => properties,
                        payload => content,
                        msgid => queue_message_id
                    );
                    SELECT JSON_SERIALIZE(content RETURNING CLOB) INTO text FROM dual;
                    ? := queue_message_id;
                    ? := text;
                END;
                """)) {

            statement.registerOutParameter(2, Types.VARBINARY);
            statement.registerOutParameter(3, Types.CLOB);

            while (true) {
                statement.setInt(1, first ? 1 : 0);
                statement.execute();
                first = false;

                QueuedMessage message = new QueuedMessage(
                        statement.getBytes(2), JSON.readTree(statement.getString(3)));

                if (plate().equals(message.content()
                        .at("/payload/vehicle/registrationNumber").asString(""))) {
                    messages.add(message);
                }
            }
        } catch (SQLException exception) {
            if (exception.getErrorCode() != NO_MESSAGE) {
                throw exception;
            }
            return messages;
        } finally {
            delivery.rollback();
        }
    }

    private void remove(byte[] queueMessageId) throws SQLException {

        try (CallableStatement statement = delivery.prepareCall("""
                DECLARE
                    options DBMS_AQ.DEQUEUE_OPTIONS_T;
                    properties DBMS_AQ.MESSAGE_PROPERTIES_T;
                    queue_message_id RAW(16);
                    content JSON;
                BEGIN
                    options.consumer_name := 'DELIVERY_SERVICE';
                    options.wait := DBMS_AQ.NO_WAIT;
                    options.msgid := ?;
                    DBMS_AQ.DEQUEUE(
                        queue_name => 'LOGIFLOW_MESSAGING.DRIVER_EVENTS_Q',
                        dequeue_options => options,
                        message_properties => properties,
                        payload => content,
                        msgid => queue_message_id
                    );
                END;
                """)) {

            statement.setBytes(1, queueMessageId);
            statement.execute();
        }
    }
}
