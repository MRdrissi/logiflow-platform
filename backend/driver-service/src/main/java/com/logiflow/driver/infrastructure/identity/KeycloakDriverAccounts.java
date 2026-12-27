package com.logiflow.driver.infrastructure.identity;

import com.logiflow.driver.domain.exception.account.EmailAlreadyUsedException;
import com.logiflow.driver.domain.exception.account.IdentityServiceUnavailableException;
import com.logiflow.driver.domain.model.Driver;
import com.logiflow.driver.domain.service.DriverAccounts;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.JsonNode;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.Map;

// Keycloak Admin API, called with the service account of the driver-service client.
// The Keycloak username is the driver ID: a new attempt always finds the same account,
// even if the email was corrected. The driver signs in with the email.
@Component
public class KeycloakDriverAccounts implements DriverAccounts {

    private static final String DRIVER_ROLE = "DRIVER";

    private final RestClient restClient;
    private final String realm;
    private final String clientId;
    private final String clientSecret;
    private final Duration invitationLifespan;

    public KeycloakDriverAccounts(
            @Value("${identity.keycloak.base-url}") String baseUrl,
            @Value("${identity.keycloak.realm}") String realm,
            @Value("${identity.keycloak.client-id}") String clientId,
            @Value("${identity.keycloak.client-secret}") String clientSecret,
            @Value("${identity.keycloak.invitation-lifespan}") Duration invitationLifespan,
            @Value("${identity.keycloak.connect-timeout}") Duration connectTimeout,
            @Value("${identity.keycloak.read-timeout}") Duration readTimeout
    ) {
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder()
                        .version(HttpClient.Version.HTTP_1_1)
                        .connectTimeout(connectTimeout)
                        .build());
        requestFactory.setReadTimeout(readTimeout);

        this.realm = realm;
        this.clientId = clientId;
        this.clientSecret = clientSecret;
        this.invitationLifespan = invitationLifespan;
        this.restClient = RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(requestFactory)
                .build();
    }

    @Override
    public String ensureAccount(Driver driver) {

        String token = accessToken();
        String accountId = findAccount(token, driver);

        if (accountId == null) {
            accountId = createAccount(token, driver);
        }

        assignDriverRole(token, accountId);

        return accountId;
    }

    @Override
    public void updateAccount(String accountId, Driver.Identity identity) {

        ResponseEntity<JsonNode> response = send(authorized(accessToken(), restClient.put()
                .uri("/admin/realms/{realm}/users/{id}", realm, accountId)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of(
                        "email", identity.email(),
                        "firstName", identity.firstName(),
                        "lastName", identity.lastName()
                ))));

        if (response.getStatusCode().isSameCodeAs(HttpStatus.CONFLICT)) {
            throw new EmailAlreadyUsedException();
        }

        requireSuccess(response);
    }

    @Override
    public void sendInvitation(String accountId) {

        requireSuccess(send(authorized(accessToken(), restClient.put()
                .uri("/admin/realms/{realm}/users/{id}/execute-actions-email?lifespan={seconds}",
                        realm, accountId, invitationLifespan.toSeconds())
                .contentType(MediaType.APPLICATION_JSON)
                .body(List.of("UPDATE_PASSWORD")))));
    }

    private String accessToken() {

        if (clientSecret.isBlank()) {
            throw new IdentityServiceUnavailableException(
                    "The Keycloak service account is not configured.");
        }

        ResponseEntity<JsonNode> response = send(restClient.post()
                .uri("/realms/{realm}/protocol/openid-connect/token", realm)
                .headers(headers -> headers.setBasicAuth(clientId, clientSecret))
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body("grant_type=client_credentials"));

        return requireText(requireSuccess(response), "access_token");
    }

    private String findAccount(String token, Driver driver) {

        JsonNode accounts = requireList(send(authorized(token, restClient.get()
                .uri("/admin/realms/{realm}/users?username={username}&exact=true",
                        realm, driver.id()))));

        return accounts.isEmpty() ? null : requireText(accounts.path(0), "id");
    }

    private String createAccount(String token, Driver driver) {

        ResponseEntity<JsonNode> response = send(authorized(token, restClient.post()
                .uri("/admin/realms/{realm}/users", realm)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of(
                        "username", driver.id().toString(),
                        "email", driver.identity().email(),
                        "firstName", driver.identity().firstName(),
                        "lastName", driver.identity().lastName(),
                        "enabled", true
                ))));

        // The username is unique by construction: only the email can already exist.
        if (response.getStatusCode().isSameCodeAs(HttpStatus.CONFLICT)) {
            throw new EmailAlreadyUsedException();
        }

        URI location = response.getHeaders().getLocation();

        if (response.getStatusCode().isError() || location == null) {
            throw unavailable(response);
        }

        String path = location.getPath();

        return path.substring(path.lastIndexOf('/') + 1);
    }

    // The role ID comes from the roles that can still be given to the account,
    // so the service account does not need to read the realm.
    private void assignDriverRole(String token, String accountId) {

        String roles = "/admin/realms/{realm}/users/{id}/role-mappings/realm";

        if (hasDriverRole(requireList(send(authorized(token,
                restClient.get().uri(roles, realm, accountId)))))) {
            return;
        }

        JsonNode available = requireList(send(authorized(token,
                restClient.get().uri(roles + "/available", realm, accountId))));

        for (JsonNode role : available) {
            if (DRIVER_ROLE.equals(role.path("name").asString(""))) {
                requireSuccess(send(authorized(token, restClient.post()
                        .uri(roles, realm, accountId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(List.of(Map.of(
                                "id", requireText(role, "id"),
                                "name", DRIVER_ROLE))))));
                return;
            }
        }

        throw new IdentityServiceUnavailableException(
                "The DRIVER role cannot be assigned in Keycloak.");
    }

    private static boolean hasDriverRole(JsonNode roles) {
        for (JsonNode role : roles) {
            if (DRIVER_ROLE.equals(role.path("name").asString(""))) {
                return true;
            }
        }
        return false;
    }

    private static RestClient.RequestHeadersSpec<?> authorized(
            String token, RestClient.RequestHeadersSpec<?> request
    ) {
        return request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
    }

    private static ResponseEntity<JsonNode> send(RestClient.RequestHeadersSpec<?> request) {
        try {
            return request
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .onStatus(HttpStatusCode::isError, (sent, received) -> {
                        // The caller decides from the status.
                    })
                    .toEntity(JsonNode.class);
        } catch (RestClientException exception) {
            throw new IdentityServiceUnavailableException(
                    "Keycloak did not answer correctly.", exception);
        }
    }

    private static JsonNode requireList(ResponseEntity<JsonNode> response) {
        JsonNode body = requireSuccess(response);
        if (body == null || !body.isArray()) {
            throw new IdentityServiceUnavailableException(
                    "Keycloak returned an unusable response.");
        }
        return body;
    }

    // Some successful responses have no body.
    private static JsonNode requireSuccess(ResponseEntity<JsonNode> response) {
        if (response.getStatusCode().isError()) {
            throw unavailable(response);
        }
        return response.getBody();
    }

    private static String requireText(JsonNode node, String field) {
        String value = node == null ? "" : node.path(field).asString("");
        if (value.isBlank()) {
            throw new IdentityServiceUnavailableException(
                    "Keycloak returned an unusable response.");
        }
        return value;
    }

    // Only the status is reported: the body may contain account data.
    private static IdentityServiceUnavailableException unavailable(
            ResponseEntity<JsonNode> response
    ) {
        return new IdentityServiceUnavailableException(
                "Keycloak refused the request: HTTP " + response.getStatusCode().value());
    }
}
