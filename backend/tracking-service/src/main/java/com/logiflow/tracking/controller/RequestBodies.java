package com.logiflow.tracking.controller;

import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

import java.util.UUID;

// Strict reading of the commands: an unknown or duplicated field is refused.
public final class RequestBodies {

    private static final JsonMapper COMMANDS = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .build();

    private RequestBodies() {
    }

    public static UUID uuid(String value) {
        if (!value.matches("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}")) {
            throw new IllegalArgumentException("A canonical UUID is required");
        }
        return UUID.fromString(value);
    }

    public static <T> T decode(byte[] body, Class<T> type) {
        try {
            T request = COMMANDS.readValue(body, type);
            if (request != null) {
                return request;
            }
        } catch (JacksonException malformed) {
            throw new IllegalArgumentException("Invalid request body", malformed);
        }
        throw new IllegalArgumentException("Missing request body");
    }
}
