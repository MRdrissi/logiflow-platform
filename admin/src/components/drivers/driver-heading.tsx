"use client";

import { useState } from "react";

import { Plus } from "lucide-react";

import {
    createDriverAction,
} from "@/app/dashboard/drivers/actions";

import {
    DriverFormWindow,
} from "@/components/drivers/driver-form-window";

import { useShowNotice } from "@/components/ui/notice";

import type { Depot } from "@/lib/api/drivers";

import { CREATION_NO_ANSWER } from "@/lib/drivers/driver-form";
import { creationNotice } from "@/lib/drivers/notices";

/** The title of the page, with the creation of a driver. */
export function DriverHeading({
  depots,
}: {
  /** A text explains why the depots are unavailable. */
  depots: Depot[] | string;
}) {
    const [open, setOpen] = useState(false);
    const showNotice = useShowNotice();

    function start() {
        if (typeof depots === "string") {
            showNotice({ success: false, text: depots });
            return;
        }

        showNotice(null);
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

            {open && typeof depots !== "string" && (
                <DriverFormWindow
                    title="Add driver"
                    submitLabel="Create driver"
                    depots={depots}
                    action={createDriverAction}
                    noAnswer={CREATION_NO_ANSWER}
                    onClose={() => setOpen(false)}
                    onSaved={(driver) => {
                        setOpen(false);
                        showNotice(creationNotice(driver));
                    }}
                />
            )}
        </>
    );
}
