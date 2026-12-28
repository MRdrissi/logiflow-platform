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
    unavailable:
        "Service temporarily unavailable. Please try again later.",
};
