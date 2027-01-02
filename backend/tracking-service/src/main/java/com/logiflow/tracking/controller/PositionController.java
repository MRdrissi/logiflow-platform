package com.logiflow.tracking.controller;

import com.logiflow.tracking.application.PositionRecorder;
import com.logiflow.tracking.dto.BatchResult;
import com.logiflow.tracking.dto.PositionBatch;

import org.springframework.http.MediaType;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/tracking/me/positions")
public class PositionController {

    private final PositionRecorder recorder;

    public PositionController(PositionRecorder recorder) {
        this.recorder = recorder;
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public BatchResult send(@RequestBody byte[] body, JwtAuthenticationToken authentication) {
        return recorder.record(authentication.getToken().getSubject(),
                RequestBodies.decode(body, PositionBatch.class).positions());
    }
}
