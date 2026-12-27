import test from "node:test";
import assert from "node:assert/strict";

import {
    failureMessages,
} from "../src/lib/api/failure-messages.ts";

import {
    firstInvalidField,
    readDriverForm,
    toDriverInput,
    toRejection,
    UNKNOWN_RESULT_MESSAGE,
    validateDriverForm,
} from "../src/lib/drivers/driver-form.ts";

// Synthetic values from docs/contracts/driver-service/v1.md.

const valid = {
    firstName: "Hélène",
    lastName: "El Test-O'Neil",
    email: "youssef.test@example.com",
    phoneNumber: "+212600000003",
    depotCode: "RABAT",
    registrationNumber: "41235-A-1",
    brand: "Renault",
    model: "Kangoo",
};

function formOf(values) {
    const form = new FormData();

    for (const [name, value] of Object.entries(values)) {
        form.set(name, value);
    }

    return form;
}

test("reads the fields without surrounding spaces", () => {
    const form = formOf({
        ...valid,
        firstName: "  Hélène ",
        phoneNumber: " +212 6 00 00 00 03",
        accountStatus: "ACTIVE",
    });

    assert.deepEqual(readDriverForm(form), valid);
});

test("reads missing fields and files as empty values", () => {
    const form = formOf({ email: new Blob(["text"]) });

    for (const value of Object.values(readDriverForm(form))) {
        assert.equal(value, "");
    }
});

test("accepts a valid form", () => {
    assert.deepEqual(validateDriverForm(valid), {});
    assert.equal(firstInvalidField({}), undefined);
});

test("requires every field", () => {
    const errors = validateDriverForm(readDriverForm(new FormData()));

    assert.deepEqual(Object.keys(errors), Object.keys(valid));
    assert.equal(firstInvalidField(errors), "firstName");
});

test("rejects the values refused by the service", () => {
    const invalidValues = [
        ["firstName", "a".repeat(101)],
        ["firstName", "Test <b>"],
        ["lastName", "Test/Test"],
        ["email", "test"],
        ["email", "test@example"],
        ["email", "tést@example.com"],
        ["email", `test@${"a".repeat(250)}.com`],
        ["phoneNumber", "0600000003"],
        ["phoneNumber", "+2126"],
        ["phoneNumber", "+2126000000031234"],
        ["brand", "a".repeat(51)],
        ["model", "a".repeat(51)],
        ["registrationNumber", "a".repeat(21)],
    ];

    for (const [field, value] of invalidValues) {
        const errors = validateDriverForm({ ...valid, [field]: value });

        assert.deepEqual(Object.keys(errors), [field]);
    }
});

test("accepts the longest values", () => {
    assert.deepEqual(
        validateDriverForm({
            ...valid,
            firstName: "a".repeat(100),
            email: "Test.Upper@Example.com",
            brand: "a".repeat(50),
            registrationNumber: "a".repeat(20),
        }),
        {}
    );
});

test("builds the request of the contract", () => {
    const { brand, model, registrationNumber, ...identity } = valid;

    assert.deepEqual(toDriverInput(valid), {
        ...identity,
        vehicle: { type: "CAR", brand, model, registrationNumber },
    });
});

test("shows a refusal next to its field", () => {
    assert.deepEqual(toRejection("email-used", failureMessages), {
        errors: { email: failureMessages["email-used"] },
    });
    assert.deepEqual(
        toRejection("registration-used", failureMessages),
        {
            errors: {
                registrationNumber:
                    failureMessages["registration-used"],
            },
        }
    );
    assert.deepEqual(toRejection("unavailable", failureMessages), {
        errors: {},
        message: failureMessages.unavailable,
    });
});

test("warns that a request without answer may have succeeded", () => {
    assert.equal(
        toRejection("network", failureMessages).message,
        UNKNOWN_RESULT_MESSAGE
    );
});
