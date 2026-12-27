import type { Notice } from "@/components/ui/notice";

import type { SavedDriver } from "@/lib/drivers/driver-form";

/** A PENDING account means that the invitation was not sent. */
export function creationNotice(
    { name, email, accountStatus }: SavedDriver
): Notice {
    return accountStatus === "PENDING"
        ? {
            success: false,
            text: `${name} was created, but the invitation could not ` +
                `be sent to ${email}.`,
        }
        : {
            success: true,
            text: `${name} was created. The invitation was sent to ` +
                `${email}.`,
        };
}

/** A new email needs a new invitation until the account is activated. */
export function updateNotice(
    { name, email, accountStatus }: SavedDriver,
    previousEmail: string
): Notice {
    if (email !== previousEmail) {
        if (accountStatus === "PENDING") {
            return {
                success: false,
                text: `${name} was updated, but no invitation was sent ` +
                    `to ${email}.`,
            };
        }

        if (accountStatus === "SENT") {
            return {
                success: true,
                text: `${name} was updated. A new invitation was sent ` +
                    `to ${email}.`,
            };
        }
    }

    return { success: true, text: `${name} was updated.` };
}
