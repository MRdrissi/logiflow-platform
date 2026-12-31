package com.logiflow.driver.controller.transfer;

import com.logiflow.driver.application.command.transfer.TransferHandler;
import com.logiflow.driver.application.query.transfer.TransferQueries;
import com.logiflow.driver.domain.model.transfer.Transfer;

import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

// The token alone identifies the driver.
@RestController
@RequestMapping("/api/drivers/me/transfers")
public class TransferController {

    private final TransferQueries transfers;
    private final TransferHandler confirmations;

    public TransferController(TransferQueries transfers, TransferHandler confirmations) {
        this.transfers = transfers;
        this.confirmations = confirmations;
    }

    @GetMapping
    public List<Transfer> pending(JwtAuthenticationToken authentication) {
        return transfers.pending(authentication.getToken().getSubject());
    }

    @PostMapping("/{deliveryId}/confirm-handover")
    public Transfer confirmHandover(
            @PathVariable UUID deliveryId, JwtAuthenticationToken authentication
    ) {
        return confirmations.confirmHandover(authentication.getToken().getSubject(), deliveryId);
    }

    @PostMapping("/{deliveryId}/confirm-receipt")
    public Transfer confirmReceipt(
            @PathVariable UUID deliveryId, JwtAuthenticationToken authentication
    ) {
        return confirmations.confirmReceipt(authentication.getToken().getSubject(), deliveryId);
    }
}
