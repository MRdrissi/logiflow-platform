"use client";

import { useRouter } from "next/navigation";
import { useEffect, useRef, useState } from "react";

import {
    updateDriverAction,
} from "@/app/dashboard/drivers/actions";

import {
    DriverFormWindow,
} from "@/components/drivers/driver-form-window";

import { Modal } from "@/components/ui/modal";
import { useShowNotice } from "@/components/ui/notice";

import type { Depot, Driver } from "@/lib/api/drivers";

import {
    toDriverFormValues,
    UPDATE_NO_ANSWER,
    type SavedDriver,
} from "@/lib/drivers/driver-form";

import { updateNotice } from "@/lib/drivers/notices";

export type EditorContent =
    | { driver: Driver; depots: Depot[] }
    /** Explains why this driver cannot be edited. */
    | string;

/** The form of an existing driver. The URL decides whether it is open. */
export function DriverEditor({
  content,
  closeHref,
}: {
  content: EditorContent;
  closeHref: string;
}) {
    const router = useRouter();
    const showNotice = useShowNotice();

    // Close at once, without waiting for the new URL.
    const [closed, setClosed] = useState(false);

    function close() {
        setClosed(true);

        // Replace: going back must not open the window again.
        router.replace(closeHref, { scroll: false });
    }

    if (closed) {
        return null;
    }

    if (typeof content === "string") {
        return <Unavailable message={content} onClose={close} />;
    }

    const { driver, depots } = content;

    function finish(saved: SavedDriver) {
        close();
        router.refresh();
        showNotice(updateNotice(saved, driver.email));
    }

    return (
        <DriverFormWindow
            // Reloaded data opens a new form, only if it has changed.
            key={driver.version}
            title="Edit driver"
            submitLabel="Save changes"
            depots={depots}
            initialValues={toDriverFormValues(driver)}
            action={updateDriverAction.bind(
                null,
                driver.id,
                driver.version
            )}
            noAnswer={UPDATE_NO_ANSWER}
            onSaved={finish}
            onClose={close}
        />
    );
}

function Unavailable({
  message,
  onClose,
}: {
  message: string;
  onClose: () => void;
}) {
    const dialog = useRef<HTMLDialogElement>(null);

    useEffect(() => {
        const element = dialog.current;

        if (element && !element.open) {
            element.showModal();
        }

        return () => element?.close();
    }, []);

    return (
        <Modal
            ref={dialog}
            titleId="driver-unavailable-title"
            title="Edit driver"
            onClose={onClose}
            onClosed={() => {
                if (dialog.current && !dialog.current.open) {
                    onClose();
                }
            }}
        >
            <p role="alert" className="mt-4 text-sm text-error">
                {message}
            </p>

            <div className="mt-6 flex justify-end">
                <button
                    type="button"
                    onClick={onClose}
                    className="outlined-button"
                >
                    Close
                </button>
            </div>
        </Modal>
    );
}
