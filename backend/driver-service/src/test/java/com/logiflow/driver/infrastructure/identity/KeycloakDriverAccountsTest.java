package com.logiflow.driver.infrastructure.identity;

import com.logiflow.driver.domain.exception.account.EmailAlreadyUsedException;
import com.logiflow.driver.domain.exception.account.IdentityServiceUnavailableException;
import com.logiflow.driver.domain.model.enums.AccountStatus;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import static com.logiflow.driver.DriverFixtures.DRIVER_ID;
import static com.logiflow.driver.DriverFixtures.IDENTITY;
import static com.logiflow.driver.DriverFixtures.driver;
import static org.junit.jupiter.api.Assertions.*;

// A local HTTP server plays Keycloak: no real account and no real secret.
class KeycloakDriverAccountsTest {

    private static final String USERS = "/admin/realms/smartdelivery/users";
    private static final String ROLES = USERS + "/account-1/role-mappings/realm";
    private static final String DRIVER_ROLE = "[{\"id\":\"role-1\",\"name\":\"DRIVER\"}]";

    private final Map<String, Reply> replies = new ConcurrentHashMap<>();
    private final List<String> requests = new CopyOnWriteArrayList<>();

    private HttpServer server;

    private record Reply(int status, String body) {
    }

    @BeforeEach
    void startKeycloak() throws IOException {

        replies.put("POST /realms/smartdelivery/protocol/openid-connect/token",
                new Reply(200, "{\"access_token\":\"test-token\"}"));
        replies.put("GET " + USERS, new Reply(200, "[]"));
        replies.put("POST " + USERS, new Reply(201, ""));
        replies.put("GET " + ROLES, new Reply(200, "[]"));
        replies.put("GET " + ROLES + "/available", new Reply(200, DRIVER_ROLE));
        replies.put("POST " + ROLES, new Reply(204, ""));
        replies.put("PUT " + USERS + "/account-1/execute-actions-email", new Reply(204, ""));
        replies.put("PUT " + USERS + "/account-1", new Reply(204, ""));

        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {

            String target = exchange.getRequestMethod() + " " + exchange.getRequestURI().getPath();
            String body = new String(
                    exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            requests.add(exchange.getRequestMethod() + " " + exchange.getRequestURI() + " " + body);

            Reply reply = replies.getOrDefault(target, new Reply(404, "{}"));
            byte[] content = reply.body().getBytes(StandardCharsets.UTF_8);

            exchange.getResponseHeaders().set("Content-Type", "application/json");
            if (reply.status() == 201) {
                exchange.getResponseHeaders().set("Location",
                        "http://127.0.0.1" + USERS + "/account-1");
            }
            exchange.sendResponseHeaders(
                    reply.status(), content.length == 0 ? -1 : content.length);
            if (content.length > 0) {
                exchange.getResponseBody().write(content);
            }
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stopKeycloak() {
        server.stop(0);
    }

    @Test
    void createsTheAccountWithTheDriverRole() {

        assertEquals("account-1", accounts("test-secret").ensureAccount(driver(AccountStatus.PENDING)));

        String creation = request("POST " + USERS + " ");
        assertTrue(creation.contains("\"username\":\"" + DRIVER_ID + "\""), creation);
        assertTrue(creation.contains("\"email\":\"youssef.test@example.com\""), creation);
        assertFalse(creation.contains("credentials"), creation);

        assertTrue(request("POST " + ROLES + " ").contains("\"id\":\"role-1\""));
    }

    @Test
    void reusesTheAccountOfAPreviousAttempt() {
        replies.put("GET " + USERS, new Reply(200, "[{\"id\":\"account-1\"}]"));
        replies.put("GET " + ROLES, new Reply(200, DRIVER_ROLE));

        assertEquals("account-1", accounts("test-secret").ensureAccount(driver(AccountStatus.PENDING)));

        assertTrue(requests.stream().noneMatch(sent -> sent.startsWith("POST /admin")));
    }

    @Test
    void reportsAnEmailUsedByAnotherAccount() {
        replies.put("POST " + USERS, new Reply(409, "{\"errorMessage\":\"exists\"}"));

        assertThrows(EmailAlreadyUsedException.class, () ->
                accounts("test-secret").ensureAccount(driver(AccountStatus.PENDING)));
    }

    @Test
    void failsWhenTheRoleCannotBeAssigned() {
        replies.put("GET " + ROLES + "/available", new Reply(200, "[]"));

        assertThrows(IdentityServiceUnavailableException.class, () ->
                accounts("test-secret").ensureAccount(driver(AccountStatus.PENDING)));
    }

    @Test
    void updatesOnlyTheNameAndTheEmail() {

        accounts("test-secret").updateAccount("account-1", IDENTITY);

        String update = request("PUT " + USERS + "/account-1 ");
        assertTrue(update.contains("\"email\":\"youssef.test@example.com\""), update);
        assertFalse(update.contains("username"), update);
        assertFalse(update.contains("enabled"), update);
    }

    @Test
    void reportsANewEmailUsedByAnotherAccount() {
        replies.put("PUT " + USERS + "/account-1", new Reply(409, "{}"));

        assertThrows(EmailAlreadyUsedException.class, () ->
                accounts("test-secret").updateAccount("account-1", IDENTITY));
    }

    @Test
    void sendsAPasswordInvitationValidFor72Hours() {

        accounts("test-secret").sendInvitation("account-1");

        String email = request("PUT ");
        assertTrue(email.contains("lifespan=259200"), email);
        assertTrue(email.endsWith("[\"UPDATE_PASSWORD\"]"), email);
    }

    @Test
    void reportsAnEmailThatCannotBeSent() {
        replies.put("PUT " + USERS + "/account-1/execute-actions-email", new Reply(500, "{}"));

        assertThrows(IdentityServiceUnavailableException.class, () ->
                accounts("test-secret").sendInvitation("account-1"));
    }

    @Test
    void reportsAnUnreachableKeycloak() {

        assertThrows(IdentityServiceUnavailableException.class, () ->
                accounts(1, "test-secret").sendInvitation("account-1"));
    }

    @Test
    void doesNotCallKeycloakWithoutASecret() {

        assertThrows(IdentityServiceUnavailableException.class, () ->
                accounts("").ensureAccount(driver(AccountStatus.PENDING)));

        assertTrue(requests.isEmpty());
    }

    private String request(String start) {
        return requests.stream().filter(sent -> sent.startsWith(start)).findFirst().orElseThrow();
    }

    private KeycloakDriverAccounts accounts(String secret) {
        return accounts(server.getAddress().getPort(), secret);
    }

    private static KeycloakDriverAccounts accounts(int port, String secret) {
        return new KeycloakDriverAccounts(
                "http://127.0.0.1:" + port,
                "smartdelivery", "driver-service", secret,
                Duration.ofHours(72), Duration.ofSeconds(2), Duration.ofSeconds(5));
    }
}
