package com.logiflow.delivery.application.idempotency;

import com.logiflow.delivery.domain.command.CancelDelivery;
import com.logiflow.delivery.domain.command.CreateDelivery;
import com.logiflow.delivery.domain.model.valueobjects.Parcel;
import com.logiflow.delivery.domain.model.valueobjects.location.Address;
import com.logiflow.delivery.domain.model.valueobjects.location.DeliveryPoint;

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

        // Price is server-derived from the quote, so the quote ID covers it.
        add(digest, command.quoteId().toString());
        addOrder(digest, command.pickup(), command.destination(), command.parcel());

        return HexFormat.of().formatHex(digest.digest());
    }

    // Detects any change between the quoted order and the confirmed one.
    public static String forOrder(
            DeliveryPoint pickup, DeliveryPoint destination, Parcel parcel
    ) {
        MessageDigest digest = newDigest();

        add(digest, "DeliveryOrder");
        addOrder(digest, pickup, destination, parcel);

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

        add(digest, command.cancellation().reason().name());
        add(digest, command.cancellation().comment());

        return HexFormat.of().formatHex(digest.digest());
    }

    private static void addOrder(
            MessageDigest digest, DeliveryPoint pickup, DeliveryPoint destination, Parcel parcel
    ) {
        addPoint(digest, pickup);
        addPoint(digest, destination);
        add(digest, parcel.category());
        add(digest, parcel.description());
        add(digest, parcel.fragile().toString());
        add(digest, parcel.weightKg().toString());
        add(digest, parcel.lengthCm().toString());
        add(digest, parcel.widthCm().toString());
        add(digest, parcel.heightCm().toString());
    }

    private static void addPoint(MessageDigest digest, DeliveryPoint point) {
        add(digest, point.contact().fullName());
        add(digest, point.contact().phoneNumber());
        Address address = point.address();

        add(digest, address.street());
        add(digest, address.city());
        add(digest, address.postalCode());
        add(digest, address.countryCode());
        add(digest, address.hasCoordinates() ? address.latitude().toString() : null);
        add(digest, address.hasCoordinates() ? address.longitude().toString() : null);
        add(digest, point.timeWindow().startAt().toString());
        add(digest, point.timeWindow().endAt().toString());
        add(digest, point.instructions());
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
