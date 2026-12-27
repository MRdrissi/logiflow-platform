"use server";

import { refresh } from "next/cache";

import {
    createDriver,
} from "@/lib/api/driver-commands";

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
    readDriverForm,
    toDriverInput,
    toRejection,
    validateDriverForm,
    type DriverFormResult,
} from "@/lib/drivers/driver-form";

import { driverName } from "@/lib/drivers/format";

/** Anyone can call a Server Action: never trust what it receives. */
export async function createDriverAction(
    form: FormData
): Promise<DriverFormResult> {
    await requireAdminSession();

    const values = readDriverForm(form);
    const errors = validateDriverForm(values);

    if (Object.keys(errors).length > 0) {
        return { status: "rejected", errors };
    }

    const result = await loadOrFailure(
        createDriver(toDriverInput(values))
    );

    if (typeof result === "string") {
        return {
            status: "rejected",
            ...toRejection(result, failureMessages),
        };
    }

    // Show the new driver in the list.
    refresh();

    return {
        status: "saved",
        name: driverName(result),
        email: result.email,
        invited: result.accountStatus !== "PENDING",
    };
}
