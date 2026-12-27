"use client";

import { unstable_rethrow, useRouter } from "next/navigation";
import {
    useEffect,
    useRef,
    useState,
    useTransition,
    type FormEvent,
    type InputHTMLAttributes,
} from "react";

import { ChevronDown, RefreshCw } from "lucide-react";

import { Modal } from "@/components/ui/modal";

import type { Depot } from "@/lib/api/drivers";

import {
    firstInvalidField,
    hasSameValues,
    readDriverForm,
    validateDriverForm,
    type DriverField,
    type DriverFormRejection,
    type DriverFormResult,
    type DriverFormValues,
    type SavedDriver,
} from "@/lib/drivers/driver-form";

const NO_REJECTION: DriverFormRejection = { errors: {} };

/** Open while it is rendered. A refused form keeps what was typed. */
export function DriverFormWindow({
  title,
  submitLabel,
  depots,
  initialValues,
  action,
  noAnswer,
  onSaved,
  onClose,
}: {
  title: string;
  submitLabel: string;
  depots: Depot[];
  /** With them, only a real change can be submitted. */
  initialValues?: DriverFormValues;
  action: (form: FormData) => Promise<DriverFormResult>;
  /** Shown when the request fails without an answer. */
  noAnswer: DriverFormRejection;
  onSaved: (driver: SavedDriver) => void;
  onClose: () => void;
}) {
    const router = useRouter();

    const dialog = useRef<HTMLDialogElement>(null);
    const form = useRef<HTMLFormElement>(null);

    const [saving, startSaving] = useTransition();
    const [{ errors, message, reload }, setRejection] =
        useState(NO_REJECTION);

    const [changed, setChanged] = useState(!initialValues);

    useEffect(() => {
        const element = dialog.current;

        if (element && !element.open) {
            element.showModal();
        }

        // A hidden page must not keep a window open.
        return () => element?.close();
    }, []);

    function reject(rejection: DriverFormRejection) {
        setRejection(rejection);

        const field = firstInvalidField(rejection.errors);

        if (field) {
            form.current
                ?.querySelector<HTMLElement>(`[name="${field}"]`)
                ?.focus();
        }
    }

    function submit(event: FormEvent<HTMLFormElement>) {
        // A form action would empty the fields after a refusal.
        event.preventDefault();

        if (saving) {
            return;
        }

        const data = new FormData(event.currentTarget);
        const invalid = validateDriverForm(readDriverForm(data));

        if (firstInvalidField(invalid)) {
            reject({ errors: invalid });
            return;
        }

        setRejection(NO_REJECTION);

        startSaving(async () => {
            const result = await send(data);

            if (result.status === "saved") {
                onSaved(result.driver);
            } else {
                reject(result);
            }
        });
    }

    async function send(data: FormData): Promise<DriverFormResult> {
        try {
            return await action(data);

        } catch (error) {
            // Let Next.js handle redirects to the sign-in page.
            unstable_rethrow(error);

            return { status: "rejected", ...noAnswer };
        }
    }

    function checkChanges(event: FormEvent<HTMLFormElement>) {
        if (initialValues) {
            const values = readDriverForm(
                new FormData(event.currentTarget)
            );

            setChanged(!hasSameValues(values, initialValues));
        }
    }

    /** The caller opens a new form if the driver has changed. */
    function loadAgain() {
        startSaving(() => {
            setRejection(NO_REJECTION);
            router.refresh();
        });
    }

    // The result of a request in progress must stay visible.
    function close() {
        if (!saving) {
            onClose();
        }
    }

    return (
        <Modal
            ref={dialog}
            titleId="driver-form-title"
            title={title}
            wide
            onClose={close}
            onCancel={(event) => {
                event.preventDefault();
                close();
            }}
            onClosed={() => {
                // The browser may close the window without asking. There is
                // no window left when the page itself goes away.
                if (dialog.current && !dialog.current.open) {
                    onClose();
                }
            }}
        >
            <form
                ref={form}
                onSubmit={submit}
                onChange={checkChanges}
                autoComplete="off"
                noValidate
            >
                <fieldset className="mt-2">
                    <legend className="text-sm font-semibold
                                       text-primary">
                        Personal information
                    </legend>

                    <div className="mt-2 grid gap-x-4 sm:grid-cols-2">
                        <TextField
                            name="firstName"
                            defaultValue={initialValues?.firstName}
                            label="First name"
                            error={errors.firstName}
                        />

                        <TextField
                            name="lastName"
                            defaultValue={initialValues?.lastName}
                            label="Last name"
                            error={errors.lastName}
                        />

                        <TextField
                            name="email"
                            defaultValue={initialValues?.email}
                            label="Email"
                            type="email"
                            placeholder="name@example.com"
                            error={errors.email}
                        />

                        <TextField
                            name="phoneNumber"
                            defaultValue={initialValues?.phoneNumber}
                            label="Phone"
                            type="tel"
                            placeholder="+212600000003"
                            error={errors.phoneNumber}
                        />
                    </div>
                </fieldset>

                <fieldset className="mt-1">
                    <legend className="text-sm font-semibold
                                       text-primary">
                        Work assignment and vehicle
                    </legend>

                    <div className="mt-2 grid gap-x-4 sm:grid-cols-2">
                        <DepotField
                            depots={depots}
                            defaultValue={initialValues?.depotCode}
                            error={errors.depotCode}
                        />

                        <TextField
                            name="registrationNumber"
                            defaultValue={initialValues?.registrationNumber}
                            label="License plate"
                            placeholder="41235-A-1"
                            error={errors.registrationNumber}
                        />

                        <TextField
                            name="brand"
                            defaultValue={initialValues?.brand}
                            label="Brand"
                            error={errors.brand}
                        />

                        <TextField
                            name="model"
                            defaultValue={initialValues?.model}
                            label="Model"
                            error={errors.model}
                        />
                    </div>

                    {/* Fixed by the Driver Service: never submitted. */}
                    <div className="grid grid-cols-3 gap-4">
                        <FixedField label="Vehicle type" value="Car" />
                        <FixedField label="Weight (kg)" value="500" />
                        <FixedField label="Volume (m³)" value="3" />
                    </div>
                </fieldset>

                <div className="mt-4 flex flex-wrap items-center
                                justify-end gap-3">
                    {message && (
                        <p
                            role="alert"
                            className="min-w-48 flex-1 text-xs
                                       whitespace-pre-line text-error"
                        >
                            {message}
                        </p>
                    )}

                    {reload && (
                        <button
                            type="button"
                            onClick={loadAgain}
                            disabled={saving}
                            aria-label="Reload"
                            className="flex size-10 shrink-0 items-center
                                       justify-center rounded-full
                                       text-primary
                                       hover:bg-primary-container
                                       disabled:opacity-60"
                        >
                            <RefreshCw
                                size={20}
                                strokeWidth={2}
                                aria-hidden="true"
                            />
                        </button>
                    )}

                    <button
                        type="button"
                        onClick={close}
                        disabled={saving}
                        className="outlined-button
                                   disabled:opacity-60"
                    >
                        Cancel
                    </button>

                    <button
                        type="submit"
                        disabled={saving || !changed}
                        className="primary-button min-w-40
                                   disabled:bg-border
                                   disabled:text-muted"
                    >
                        {saving ? "Saving..." : submitLabel}
                    </button>
                </div>
            </form>
        </Modal>
    );
}

function TextField({
  name,
  label,
  error,
  ...input
}: {
  name: DriverField;
  label: string;
  error?: string;
} & InputHTMLAttributes<HTMLInputElement>) {
    return (
        <div>
            <label htmlFor={name} className="block text-sm font-medium">
                {label}
            </label>

            <input
                {...input}
                id={name}
                name={name}
                required
                autoComplete="off"
                {...errorAttributes(name, error)}
                className="text-input mt-1 w-full"
            />

            <FieldError name={name} error={error} />
        </div>
    );
}

/** Without a name, the browser leaves the value out of the form. */
function FixedField({
  label,
  value,
}: {
  label: string;
  value: string;
}) {
    return (
        <label className="text-sm font-medium">
            {label}

            <input
                value={value}
                disabled
                className="text-input mt-1 w-full cursor-not-allowed
                           bg-background text-muted"
            />
        </label>
    );
}

function DepotField({
  depots,
  defaultValue = "",
  error,
}: {
  depots: Depot[];
  defaultValue?: string;
  error?: string;
}) {
    return (
        <div>
            <label
                htmlFor="depotCode"
                className="block text-sm font-medium"
            >
                Depot
            </label>

            <div className="relative mt-1">
                <select
                    id="depotCode"
                    name="depotCode"
                    required
                    defaultValue={defaultValue}
                    {...errorAttributes("depotCode", error)}
                    className="text-input w-full appearance-none pr-12"
                >
                    {/* Shown in the field, but not in the list. */}
                    <option value="" disabled hidden>
                        Select a depot
                    </option>

                    {depots.map((depot) => (
                        <option key={depot.code} value={depot.code}>
                            {depot.name}
                        </option>
                    ))}
                </select>

                {/* right-4 sets the position of the arrow. */}
                <ChevronDown
                    size={20}
                    strokeWidth={2}
                    className="pointer-events-none absolute right-4
                               top-1/2 -translate-y-1/2 text-muted"
                    aria-hidden="true"
                />
            </div>

            <FieldError name="depotCode" error={error} />
        </div>
    );
}

function errorAttributes(name: DriverField, error?: string) {
    return {
        "aria-invalid": error !== undefined,
        "aria-describedby": error ? `${name}-error` : undefined,
    };
}

/** Always takes one line: the window keeps its height with errors. */
function FieldError({
  name,
  error,
}: {
  name: DriverField;
  error?: string;
}) {
    return (
        <p
            id={`${name}-error`}
            className="min-h-5 pt-0.5 text-xs text-error"
        >
            {error}
        </p>
    );
}
