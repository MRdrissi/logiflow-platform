import type {
    GatewayFailure,
} from "@/lib/api/gateway-client";

export const failureMessages: Record<GatewayFailure, string> = {
    network:
        "Unable to reach the server. Please try again.",
    unauthorized:
        "Your session could not be verified. Please sign in again.",
    forbidden:
        "Access denied. Your account cannot access this information.",
    invalid:
        "The request is invalid. Please try again.",
    "not-found":
        "The requested information was not found.",
    "email-used":
        "This email address is already used by another account.",
    "registration-used":
        "This registration number is already used by another driver.",
    "version-conflict":
        "This driver has changed. Reload the details before editing.",
    "driver-busy":
        "This driver is on a route and cannot be edited.",
    "account-activated":
        "This account is already activated.",
    "identity-unavailable":
        "The account service is unavailable. Please try again later.",
    unavailable:
        "Service temporarily unavailable. Please try again later.",
};
