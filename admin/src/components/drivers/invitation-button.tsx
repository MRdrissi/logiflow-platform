"use client";

import { unstable_rethrow } from "next/navigation";
import { useTransition } from "react";

import {
    sendInvitationAction,
} from "@/app/dashboard/drivers/actions";

import { useShowNotice, type Notice } from "@/components/ui/notice";

import { invitationNotice } from "@/lib/drivers/notices";

/** Sends the invitation again, for example after the link expired. */
export function InvitationButton({ driverId }: { driverId: string }) {
    const showNotice = useShowNotice();
    const [sending, startSending] = useTransition();

    function start() {
        showNotice(null);

        startSending(async () => {
            showNotice(await send(driverId));
        });
    }

    return (
        <button
            type="button"
            onClick={start}
            disabled={sending}
            className="outlined-button bg-surface
                       hover:bg-primary-container
                       disabled:opacity-60"
        >
            {sending ? "Sending..." : "Resend invitation"}
        </button>
    );
}

async function send(driverId: string): Promise<Notice> {
    try {
        return await sendInvitationAction(driverId);

    } catch (error) {
        // Let Next.js handle redirects to the sign-in page.
        unstable_rethrow(error);

        return invitationNotice("network");
    }
}
