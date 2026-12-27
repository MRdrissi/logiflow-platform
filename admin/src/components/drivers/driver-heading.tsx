"use client";

import { useEffect, useState } from "react";

import { CircleAlert, CircleCheck, Plus, X } from "lucide-react";

import {
    createDriverAction,
} from "@/app/dashboard/drivers/actions";

import {
    DriverFormWindow,
} from "@/components/drivers/driver-form-window";

import type { Depot } from "@/lib/api/drivers";

const SUCCESS_NOTICE_MS = 3000;

type Notice = { success: boolean; text: string };

/** The title of the page, with the creation of a driver. */
export function DriverHeading({
  depots,
}: {
  /** A text explains why the depots are unavailable. */
  depots: Depot[] | string;
}) {
    const [open, setOpen] = useState(false);
    const [notice, setNotice] = useState<Notice | null>(null);

    // A problem stays visible until the administrator closes it.
    useEffect(() => {
        if (!notice?.success) {
            return;
        }

        const timer = window.setTimeout(
            () => setNotice(null),
            SUCCESS_NOTICE_MS
        );

        return () => window.clearTimeout(timer);
    }, [notice]);

    function start() {
        if (typeof depots === "string") {
            setNotice({ success: false, text: depots });
            return;
        }

        setNotice(null);
        setOpen(true);
    }

    return (
        <>
            <div className="flex flex-wrap items-center
                            justify-between gap-4">
                <h1 className="page-title">
                    Drivers
                </h1>

                {/* The negative margin keeps the height of the title. */}
                <button
                    type="button"
                    onClick={start}
                    aria-label="Add driver"
                    aria-haspopup="dialog"
                    className="outlined-button bg-surface
                               hover:bg-primary-container
                               sm:-my-2.5"
                >
                    <Plus
                        size={20}
                        strokeWidth={2}
                        aria-hidden="true"
                    />

                    Add
                </button>
            </div>

            {notice && (
                <NoticeMessage
                    notice={notice}
                    onDismiss={() => setNotice(null)}
                />
            )}

            {open && typeof depots !== "string" && (
                <DriverFormWindow
                    title="Add driver"
                    submitLabel="Create driver"
                    depots={depots}
                    action={createDriverAction}
                    onClose={() => setOpen(false)}
                    onSaved={({ name, email, invited }) => {
                        setOpen(false);
                        setNotice({
                            success: invited,
                            text: invited
                                ? `${name} was created. The invitation ` +
                                    `was sent to ${email}.`
                                : `${name} was created, but the ` +
                                    "invitation could not be sent " +
                                    `to ${email}.`,
                        });
                    }}
                />
            )}
        </>
    );
}

function NoticeMessage({
  notice: { success, text },
  onDismiss,
}: {
  notice: Notice;
  onDismiss: () => void;
}) {
    const Icon = success ? CircleCheck : CircleAlert;

    return (
        <div
            role={success ? "status" : "alert"}
            // On small screens, stay above the navigation bar.
            className={`fixed bottom-24 right-4 z-20 flex max-w-md
                        items-center gap-3 rounded-xl py-3 pl-4 pr-3
                        text-sm text-white shadow-lg
                        max-sm:left-4 lg:bottom-4
                        ${success ? "bg-success" : "bg-warning"}`}
        >
            <Icon
                size={20}
                strokeWidth={2}
                className="shrink-0"
                aria-hidden="true"
            />

            <p className="flex-1 wrap-anywhere">{text}</p>

            <button
                type="button"
                onClick={onDismiss}
                className="flex size-8 shrink-0 items-center
                           justify-center rounded-full
                           hover:bg-white/20"
            >
                <X size={18} strokeWidth={2} aria-hidden="true" />

                <span className="sr-only">Dismiss</span>
            </button>
        </div>
    );
}
