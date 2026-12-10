package com.logiflow.delivery.application.idempotency;

import com.logiflow.delivery.domain.command.CancelDelivery;
import com.logiflow.delivery.domain.command.CreateDelivery;
import com.logiflow.delivery.domain.model.Address;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

public final class CommandFingerprint {

    private CommandFingerprint() {
    }

    public static String forCreate(CreateDelivery command) {

        MessageDigest digest = newDigest();

        add(digest, "CreateDelivery");

        addAddress(digest, command.pickupAddress());
        addAddress(digest, command.destinationAddress());

        add(digest, command.parcel().description());

        add(
                digest,
                command.parcel()
                        .weightKg()
                        .stripTrailingZeros()
                        .toString()
        );

        add(digest, command.instructions());

        return HexFormat.of().formatHex(digest.digest());
    }

    public static String forCancel(CancelDelivery command) {

        MessageDigest digest = newDigest();

        add(digest, "CancelDelivery");

        add(digest, command.deliveryId().toString());

        add(
                digest,
                Integer.toString(command.expectedVersion())
        );

        return HexFormat.of().formatHex(digest.digest());
    }

    //
    private static void addAddress(
            MessageDigest digest,
            Address address
    ) {

        add(digest, address.street());
        add(digest, address.city());
        add(digest, address.postalCode());
        add(digest, address.countryCode());
    }

    private static void add(
            MessageDigest digest,
            String value
    ) {

        if (value == null) {

            digest.update(
                    ByteBuffer.allocate(Integer.BYTES)
                            .putInt(-1)
                            .array()
            );

            return;
        }

        byte[] bytes = value.getBytes(
                StandardCharsets.UTF_8
        );

        digest.update(
                ByteBuffer.allocate(Integer.BYTES)
                        .putInt(bytes.length)
                        .array()
        );

        digest.update(bytes);
    }

    private static MessageDigest newDigest() {

        try {

            return MessageDigest.getInstance("SHA-256");

        } catch (NoSuchAlgorithmException exception) {

            throw new IllegalStateException(
                    "SHA-256 is unavailable",
                    exception
            );
        }
    }
}