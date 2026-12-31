package com.logiflow.driver.controller.transfer;

import com.logiflow.driver.application.query.transfer.TransferQueries;
import com.logiflow.driver.domain.model.transfer.Transfer;

import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

// The token alone identifies the driver.
@RestController
@RequestMapping("/api/drivers/me/transfers")
public class TransferController {

    private final TransferQueries transfers;

    public TransferController(TransferQueries transfers) {
        this.transfers = transfers;
    }

    @GetMapping
    public List<Transfer> pending(JwtAuthenticationToken authentication) {
        return transfers.pending(authentication.getToken().getSubject());
    }
}
