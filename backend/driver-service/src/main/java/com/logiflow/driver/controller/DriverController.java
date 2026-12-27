package com.logiflow.driver.controller;

import com.logiflow.driver.application.command.CreateDriverHandler;
import com.logiflow.driver.application.command.SendInvitationHandler;
import com.logiflow.driver.domain.model.Depot;
import com.logiflow.driver.domain.repository.DepotStore;
import com.logiflow.driver.dto.DriverRequest;
import com.logiflow.driver.dto.DriverView;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.util.List;
import java.util.UUID;

// SecurityConfig reserves these operations for ADMIN.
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
    private final SendInvitationHandler invite;

    public DriverController(
            DepotStore depots, CreateDriverHandler create, SendInvitationHandler invite
    ) {
        this.depots = depots;
        this.create = create;
        this.invite = invite;
    }

    @GetMapping("/depots")
    public List<Depot> depots() {
        return depots.findAll();
    }

    @PostMapping(consumes = "application/json")
    public ResponseEntity<DriverView> create(@RequestBody byte[] body) {

        DriverView view = DriverView.from(create.handle(decode(body).toCommand()));

        return ResponseEntity.created(URI.create("/api/drivers/" + view.id())).body(view);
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

    private static DriverRequest decode(byte[] body) {
        try {
            DriverRequest request = COMMANDS.readValue(body, DriverRequest.class);
            if (request != null) {
                return request;
            }
        } catch (JacksonException malformed) {
            throw new IllegalArgumentException("Invalid driver request", malformed);
        }
        throw new IllegalArgumentException("Missing driver request");
    }
}
