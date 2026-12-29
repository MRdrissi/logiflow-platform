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
        "This email address is already used.",
    "registration-used":
        "This license plate is already used.",
    "version-conflict":
        "This driver has changed.\nReload the current data before editing.",
    "driver-busy":
        "This driver is on a route and cannot be edited.",
    "account-activated":
        "This account is already activated.",
    "identity-unavailable":
        "The account service is unavailable. Please try again later.",
    unavailable:
        "Service temporarily unavailable. Please try again later.",
};
