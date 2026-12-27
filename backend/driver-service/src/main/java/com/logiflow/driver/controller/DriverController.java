package com.logiflow.driver.controller;

import com.logiflow.driver.application.command.CreateDriverHandler;
import com.logiflow.driver.application.command.OpenProfileHandler;
import com.logiflow.driver.application.command.UpdateDriverHandler;
import com.logiflow.driver.application.command.invitation.SendInvitationHandler;
import com.logiflow.driver.application.query.DriverQueries;
import com.logiflow.driver.domain.model.Depot;
import com.logiflow.driver.domain.model.enums.AccountStatus;
import com.logiflow.driver.domain.model.enums.Availability;
import com.logiflow.driver.domain.model.enums.VehicleType;
import com.logiflow.driver.domain.repository.DepotStore;
import com.logiflow.driver.domain.repository.DriverFilter;
import com.logiflow.driver.dto.DriverPage;
import com.logiflow.driver.dto.DriverView;
import com.logiflow.driver.dto.request.DriverRequest;
import com.logiflow.driver.dto.request.UpdateDriverRequest;

import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.util.List;
import java.util.UUID;

// SecurityConfig reserves /me for DRIVER and every other operation for ADMIN.
@RestController
@RequestMapping("/api/drivers")
public class DriverController {

    // Server-owned fields such as capacities and statuses are refused.
    private static final JsonMapper COMMANDS = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .build();

    private final DepotStore depots;
    private final CreateDriverHandler create;
    private final UpdateDriverHandler update;
    private final SendInvitationHandler invite;
    private final OpenProfileHandler openProfile;
    private final DriverQueries queries;

    public DriverController(
            DepotStore depots, CreateDriverHandler create,
            UpdateDriverHandler update, SendInvitationHandler invite,
            OpenProfileHandler openProfile, DriverQueries queries
    ) {
        this.depots = depots;
        this.create = create;
        this.update = update;
        this.invite = invite;
        this.openProfile = openProfile;
        this.queries = queries;
    }

    @GetMapping("/depots")
    public List<Depot> depots() {
        return depots.findAll();
    }

    // The token alone identifies the driver.
    @GetMapping("/me")
    public DriverView ownProfile(JwtAuthenticationToken authentication) {
        return DriverView.from(openProfile.handle(authentication.getToken().getSubject()));
    }

    @GetMapping
    public DriverPage list(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) AccountStatus accountStatus,
            @RequestParam(required = false) Availability availability,
            @RequestParam(required = false) VehicleType vehicleType
    ) {
        return queries.list(new DriverFilter(
                page, size, search, accountStatus, availability, vehicleType));
    }

    @GetMapping("/{id}")
    public DriverView detail(@PathVariable String id) {
        return DriverView.from(queries.detail(uuid(id)));
    }

    @PostMapping(consumes = "application/json")
    public ResponseEntity<DriverView> create(@RequestBody byte[] body) {

        DriverView view = DriverView.from(create.handle(decode(body, DriverRequest.class).toCommand()));

        return ResponseEntity.created(URI.create("/api/drivers/" + view.id())).body(view);
    }

    @PutMapping(path = "/{id}", consumes = "application/json")
    public DriverView update(@PathVariable String id, @RequestBody byte[] body) {
        return DriverView.from(update.handle(
                decode(body, UpdateDriverRequest.class).toCommand(uuid(id))));
    }

    @PostMapping("/{id}/invitation")
    public DriverView sendInvitation(@PathVariable String id) {
        return DriverView.from(invite.handle(uuid(id)));
    }

    private static UUID uuid(String value) {
        if (!value.matches("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}")) {
            throw new IllegalArgumentException("A canonical UUID is required");
        }
        return UUID.fromString(value);
    }

    private static <T> T decode(byte[] body, Class<T> type) {
        try {
            T request = COMMANDS.readValue(body, type);
            if (request != null) {
                return request;
            }
        } catch (JacksonException malformed) {
            throw new IllegalArgumentException("Invalid driver request", malformed);
        }
        throw new IllegalArgumentException("Missing driver request");
    }
}
