import test from "node:test";
import assert from "node:assert/strict";

import {
    creationNotice,
    invitationNotice,
    updateNotice,
} from "../src/lib/drivers/notices.ts";

const email = "youssef.test@example.com";
const previousEmail = "old.test@example.com";

const driver = { name: "Youssef Test", email, accountStatus: "SENT" };
const pending = { ...driver, accountStatus: "PENDING" };
const active = { ...driver, accountStatus: "ACTIVE" };

test("reports whether the invitation of a new driver was sent", () => {
    assert.equal(creationNotice(driver).success, true);
    assert.match(creationNotice(driver).text, /was sent to youssef/);

    assert.equal(creationNotice(pending).success, false);
    assert.match(creationNotice(pending).text, /could not be sent/);
});

test("mentions an invitation only after a change of email", () => {
    for (const saved of [driver, pending, active]) {
        assert.deepEqual(updateNotice(saved, email), {
            success: true,
            text: "Youssef Test was updated.",
        });
    }

    assert.match(
        updateNotice(driver, previousEmail).text,
        /new invitation was sent/
    );
    assert.equal(updateNotice(pending, previousEmail).success, false);

    // An activated account keeps its access: no invitation is needed.
    assert.equal(
        updateNotice(active, previousEmail).text,
        "Youssef Test was updated."
    );
});

test("reports whether the invitation was sent again", () => {
    assert.deepEqual(invitationNotice(driver), {
        success: true,
        text: `The invitation was sent to ${email}.`,
    });

    for (const failure of ["account-activated", "identity-unavailable"]) {
        assert.equal(invitationNotice(failure).success, false);
    }

    assert.match(invitationNotice("network").text, /may have been sent/);
});
