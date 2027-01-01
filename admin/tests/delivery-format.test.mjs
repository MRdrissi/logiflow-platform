import test from "node:test";
import assert from "node:assert/strict";

import {
    attentionLabel,
    cancellationReasonLabel,
    deliveryEventLabel,
    deliveryStatusLabel,
    formatAddress,
    formatAmount,
    formatDay,
    formatParcelSize,
    formatTimeWindow,
    parcelCategoryLabel,
    shortClientId,
} from "../src/lib/deliveries/format.ts";

import { formatInstant } from "../src/lib/format-instant.ts";

test("labels statuses as in the contract", () => {
    assert.equal(deliveryStatusLabel("REQUESTED"), "Pending");
    assert.equal(deliveryStatusLabel("SCHEDULED"), "Scheduled");
    assert.equal(deliveryEventLabel({ type: "DeliveryAssigned" }), "Driver assigned");
    assert.equal(deliveryEventLabel({ type: "DeliveryReassigned" }), "Assignment updated");
    assert.equal(deliveryEventLabel({ type: "DeliveryInterrupted" }), "Delivery interrupted");
    const resumed = { type: "DeliveryResumed", status: "IN_TRANSIT" };
    assert.equal(
        deliveryEventLabel({ ...resumed, delayMinutes: 8 }),
        "Delivery resumed (8 min late)"
    );
    assert.equal(
        deliveryEventLabel({ ...resumed, delayMinutes: 0 }),
        "Delivery resumed"
    );
    const failed = { type: "DeliveryAttemptFailed", attempt: 2 };
    assert.equal(
        deliveryEventLabel({ ...failed, operation: "PICKUP" }),
        "Sender unavailable (attempt 2 of 2)"
    );
    assert.equal(
        deliveryEventLabel({ ...failed, operation: "DROP_OFF" }),
        "Recipient unavailable (attempt 2 of 2)"
    );
    assert.equal(
        deliveryEventLabel({ ...failed, operation: "RETURN" }),
        "Return not completed (attempt 2)"
    );
    assert.equal(deliveryStatusLabel("FAILED"), "Failed");
    assert.equal(deliveryEventLabel({ type: "DeliveryReturned" }), "Parcel returned to sender");
    assert.equal(deliveryStatusLabel("PICKING_UP"), "Picking up");
    assert.equal(
        deliveryEventLabel({ type: "DeliveryPickupStarted" }),
        "Pickup started"
    );
    assert.equal(
        deliveryEventLabel({ type: "DeliveryPickupReached" }),
        "Arrived at pickup"
    );
    assert.equal(deliveryStatusLabel("IN_TRANSIT"), "In transit");
    assert.equal(deliveryStatusLabel("DELIVERED"), "Delivered");
    assert.equal(deliveryEventLabel({ type: "DeliveryCollected" }), "Parcel collected");
    assert.equal(deliveryEventLabel({ type: "DeliveryDropOffStarted" }), "Drop-off started");
    assert.equal(deliveryEventLabel({ type: "DeliveryDropOffReached" }), "Arrived at drop-off");
    assert.equal(deliveryEventLabel({ type: "DeliveryRecipientVerified" }), "Recipient code verified");
    assert.equal(deliveryStatusLabel("CANCELLED"), "Cancelled");
});

test("labels what needs attention", () => {
    assert.equal(attentionLabel({}), undefined);
    assert.equal(
        attentionLabel({ alert: "DELAYED", delayMinutes: 8 }),
        "8 min late"
    );
    assert.equal(attentionLabel({ alert: "DELAYED" }), "Delayed");
    assert.equal(attentionLabel({ alert: "INTERRUPTED" }), "Interrupted");
    assert.equal(attentionLabel({ alert: "ABSENCE" }), "Absence");
    assert.equal(attentionLabel({ alert: "RETURN" }), "Return");
});

test("formats amounts with two decimals", () => {
    const amounts = [
        [0, "0.00"],
        [35, "35.00"],
        [60.5, "60.50"],
        [1250, "1,250.00"],
    ];

    for (const [amount, expected] of amounts) {
        assert.equal(
            formatAmount({ amount, currency: "MAD" }),
            expected
        );
    }
});

test("formats instants in the time zone of Morocco", () => {
    assert.equal(
        formatInstant("2026-01-10T12:00:00Z"),
        "10 Jan 26, 13:00"
    );

    // Already the next day in Morocco.
    assert.equal(
        formatInstant("2026-01-10T23:30:00Z"),
        "11 Jan 26, 00:30"
    );
});

test("formats a day without a time", () => {
    assert.equal(formatDay("2027-01-11"), "11 Jan 27");
});

test("labels events, cancellation reasons and categories", () => {
    assert.equal(
        deliveryEventLabel({ type: "DeliveryCreated" }),
        "Delivery created"
    );
    assert.equal(
        deliveryEventLabel({ type: "DeliveryCancelled" }),
        "Delivery cancelled"
    );
    assert.equal(
        cancellationReasonLabel("TIMING_NO_LONGER_WORKS"),
        "Timing no longer works"
    );
    assert.equal(parcelCategoryLabel("BOOKS"), "Books");
    assert.equal(parcelCategoryLabel("SPARE_PARTS"), "Spare parts");
});

test("repeats the day of a time window only when it changes", () => {
    assert.equal(
        formatTimeWindow({
            startAt: "2026-01-10T12:00:00Z",
            endAt: "2026-01-10T12:30:00Z",
        }),
        "10 Jan 26, 13:00 – 13:30"
    );

    // Midnight in Morocco is 23:00 UTC.
    assert.equal(
        formatTimeWindow({
            startAt: "2026-01-10T22:45:00Z",
            endAt: "2026-01-10T23:15:00Z",
        }),
        "10 Jan 26, 23:45 – 11 Jan 26, 00:15"
    );
});

test("formats addresses with or without a postal code", () => {
    const address = {
        street: "Avenue Hassan II",
        city: "Rabat",
        postalCode: "10000",
        countryCode: "MA",
    };

    assert.equal(
        formatAddress(address),
        "Avenue Hassan II, 10000 Rabat, MA"
    );
    assert.equal(
        formatAddress({ ...address, postalCode: null }),
        "Avenue Hassan II, Rabat, MA"
    );
});

test("formats parcel dimensions", () => {
    assert.equal(
        formatParcelSize({ lengthCm: 32, widthCm: 24, heightCm: 10.5 }),
        "32 × 24 × 10.5 cm"
    );
});

test("shortens client IDs", () => {
    assert.equal(
        shortClientId("915fdde0-75ed-41d3-8884-bc9fa540312e"),
        "915fdde0"
    );
});
