package com.logiflow.api.dto;

import java.util.List;

/**
 * @author marwane
 **/
public record MeResponse(
        String subject,
        String username,
        List<String> roles
) {}
