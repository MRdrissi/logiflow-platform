import type { DriverInput } from "@/lib/api/drivers";

import type {
    GatewayFailure,
} from "@/lib/api/gateway-client";

/*
 * The browser checks the form first, then the server checks it again.
 * The rules are those of the Driver Service, which has the last word.
 */

// In the order of the form.
const FIELDS = [
    "firstName",
    "lastName",
    "email",
    "phoneNumber",
    "depotCode",
    "registrationNumber",
    "brand",
    "model",
] as const;

export type DriverField = (typeof FIELDS)[number];

export type DriverFormValues = Record<DriverField, string>;

export type DriverFormErrors = Partial<Record<DriverField, string>>;

/** The message concerns the whole form. */
export type DriverFormRejection = {
    errors: DriverFormErrors;
    message?: string;
};

export type DriverFormResult =
    | { status: "saved"; name: string; email: string; invited: boolean }
    | ({ status: "rejected" } & DriverFormRejection);

export const UNKNOWN_RESULT_MESSAGE =
    "The server did not answer. The driver may have been saved: " +
    "search for the email before trying again.";

// Keycloak refuses these characters in names.
const FORBIDDEN_IN_NAMES = /[<>&"$%!#?§;*~/\\|^=[\]{}()]/;

const EMAIL =
    /^[a-z0-9._%+'-]{1,64}@[a-z0-9-]+(\.[a-z0-9-]+)+$/i;

const PHONE_NUMBER = /^\+[0-9]{8,15}$/;

/** Missing fields and files become empty values, which are then refused. */
export function readDriverForm(form: FormData): DriverFormValues {
    const values = Object.fromEntries(
        FIELDS.map(field => {
            const value = form.get(field);

            return [field, typeof value === "string" ? value.trim() : ""];
        })
    ) as DriverFormValues;

    return {
        ...values,
        // Accept the usual spaces: +212 6 00 00 00 03.
        phoneNumber: values.phoneNumber.replace(/\s/g, ""),
    };
}

export function validateDriverForm(
    values: DriverFormValues
): DriverFormErrors {
    const errors: DriverFormErrors = {
        firstName: nameError(values.firstName, "a first name"),
        lastName: nameError(values.lastName, "a last name"),
        email: textError(values.email, 254, "an email address") ??
            (EMAIL.test(values.email)
                ? undefined
                : "Enter a valid email address."),
        phoneNumber: PHONE_NUMBER.test(values.phoneNumber)
            ? undefined
            : "Enter a valid number.",
        depotCode: values.depotCode === ""
            ? "Select a depot."
            : undefined,
        registrationNumber: textError(
            values.registrationNumber,
            20,
            "a license plate"
        ),
        brand: textError(values.brand, 50, "a brand"),
        model: textError(values.model, 50, "a model"),
    };

    return Object.fromEntries(
        Object.entries(errors).filter(([, error]) => error)
    );
}

/** Returns the first field with an error, in the order of the form. */
export function firstInvalidField(
    errors: DriverFormErrors
): DriverField | undefined {
    return FIELDS.find(field => errors[field]);
}

export function toDriverInput(values: DriverFormValues): DriverInput {
    const { brand, model, registrationNumber, ...identity } = values;

    return {
        ...identity,
        vehicle: { type: "CAR", brand, model, registrationNumber },
    };
}

/** Shows a refusal of the Driver Service next to the field it concerns. */
export function toRejection(
    failure: GatewayFailure,
    messages: Record<GatewayFailure, string>
): DriverFormRejection {
    switch (failure) {
        case "email-used":
            return { errors: { email: messages[failure] } };

        case "registration-used":
            return {
                errors: { registrationNumber: messages[failure] },
            };

        case "network":
            return { errors: {}, message: UNKNOWN_RESULT_MESSAGE };

        default:
            return { errors: {}, message: messages[failure] };
    }
}

function nameError(value: string, label: string): string | undefined {
    return textError(value, 100, label) ??
        (FORBIDDEN_IN_NAMES.test(value)
            ? "Some characters are not allowed."
            : undefined);
}

function textError(
    value: string,
    maxLength: number,
    label: string
): string | undefined {
    if (value === "") {
        return `Enter ${label}.`;
    }

    return value.length > maxLength
        ? `Use at most ${maxLength} characters.`
        : undefined;
}
