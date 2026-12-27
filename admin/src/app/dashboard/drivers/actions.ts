"use server";

import { refresh } from "next/cache";

import {
    createDriver,
    sendDriverInvitation,
    updateDriver,
} from "@/lib/api/driver-commands";

import type { Notice } from "@/components/ui/notice";

import type { Driver } from "@/lib/api/drivers";

import {
    failureMessages,
} from "@/lib/api/failure-messages";

import {
    loadOrFailure,
} from "@/lib/api/load-or-failure";

import {
    requireAdminSession,
} from "@/lib/auth/session";

import {
    CREATION_NO_ANSWER,
    readDriverForm,
    toDriverInput,
    toRejection,
    UPDATE_NO_ANSWER,
    validateDriverForm,
    type DriverFormRejection,
    type DriverFormResult,
} from "@/lib/drivers/driver-form";

import { driverName } from "@/lib/drivers/format";
import { invitationNotice } from "@/lib/drivers/notices";

/*
 * Anyone can call a Server Action: never trust what it receives. The types
 * of the parameters are not checked at runtime.
 */

export async function createDriverAction(
    form: FormData
): Promise<DriverFormResult> {
    await requireAdminSession();

    const values = readDriverForm(form);
    const errors = validateDriverForm(values);

    if (Object.keys(errors).length > 0) {
        return { status: "rejected", errors };
    }

    const result = await saveDriver(
        createDriver(toDriverInput(values)),
        CREATION_NO_ANSWER
    );

    if (result.status === "saved") {
        // Show the new driver in the list.
        refresh();
    }

    return result;
}

/** The page loads the list again when it closes the window. */
export async function updateDriverAction(
    id: string,
    expectedVersion: number,
    form: FormData
): Promise<DriverFormResult> {
    await requireAdminSession();

    const values = readDriverForm(form);
    const errors = validateDriverForm(values);

    if (Object.keys(errors).length > 0) {
        return { status: "rejected", errors };
    }

    if (typeof id !== "string" || !Number.isInteger(expectedVersion)) {
        return {
            status: "rejected",
            errors: {},
            message: failureMessages.invalid,
        };
    }

    return saveDriver(
        updateDriver(id, { ...toDriverInput(values), expectedVersion }),
        UPDATE_NO_ANSWER
    );
}

export async function sendInvitationAction(
    id: string
): Promise<Notice> {
    await requireAdminSession();

    const result = await loadOrFailure(sendDriverInvitation(id));

    // Also after a refusal: the account may have been activated.
    refresh();

    return invitationNotice(result);
}

async function saveDriver(
    request: Promise<Driver>,
    noAnswer: DriverFormRejection
): Promise<DriverFormResult> {
    const result = await loadOrFailure(request);

    if (typeof result === "string") {
        return {
            status: "rejected",
            ...toRejection(result, failureMessages, noAnswer),
        };
    }

    return {
        status: "saved",
        driver: {
            name: driverName(result),
            email: result.email,
            accountStatus: result.accountStatus,
        },
    };
}
