const AUTH_ERRORS = {
    "session-expired":
        "Your session has expired. Please sign in again.",
    "service-unavailable":
        "Service temporarily unavailable. Please try again later.",
    "sign-in-failed":
        "Unable to sign in. Please try again.",
    "logout-incomplete":
        "You are signed out of LogiFlow, but your identity session " +
        "may still be open. Close your browser to end it.",
} as const;

export type AuthErrorCode = keyof typeof AUTH_ERRORS;

export function authErrorPath(code: AuthErrorCode): string {
    return `/?error=${code}`;
}

/** Returns a message for known codes only: the value comes from the URL. */
export function authErrorMessage(value: unknown): string | null {
    return typeof value === "string" &&
        Object.hasOwn(AUTH_ERRORS, value)
        ? AUTH_ERRORS[value as AuthErrorCode]
        : null;
}
